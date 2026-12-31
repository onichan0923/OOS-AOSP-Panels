package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.constraintlayout.widget.Barrier;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintLayout.LayoutParams;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-mdpi")
public class ClipboardPreviewStyleTest {
  private final Context c = RuntimeEnvironment.getApplication();
  private final Overlay root = new Overlay(c);
  private final FrameLayout preview = new FrameLayout(c);
  private final View border = new View(c);
  private final ScrollView scroll = new ScrollView(c);
  private final LinearLayout actions = new LinearLayout(c);
  private final TextView text = new TextView(c), hidden = new TextView(c);
  private final ImageView image = new ImageView(c);
  private final FrameLayout share = chip("Share"), remote = chip("Send to device");

  private static final class Overlay extends ConstraintLayout {
    Object mCallbacks;
    View mPreviewBorder;
    boolean attached = true;
    Overlay(Context context) { super(context); }
    @Override public boolean isAttachedToWindow() { return attached; }
  }

  private final class Controller {
    final Overlay mView = root;
    final ClipboardMinimized compact;
    Object mClipboardModel = new Object();
    android.animation.Animator mEnterAnimator, mExitAnimator;
    boolean mIsMinimized;
    int interactions, animations;
    Runnable whenBound;

    Controller() throws Exception {
      root.mCallbacks = this;
      root.mPreviewBorder = border;
      compact = new ClipboardMinimized(Overlay.class, Controller.class,
          new ClipboardPreviewStyle.Constraints(LayoutParams.class));
    }
    void minimize(boolean minimized) throws Exception {
      if (minimized) mIsMinimized = true;
      for (View child : new View[]{preview, border, actions}) child.setVisibility(minimized ? View.GONE : View.VISIBLE);
      compact.update(root, scroll, minimized);
    }
    void onInteraction() { interactions++; }
    void setExpandedView(Runnable bound) throws Exception { minimize(false); whenBound = bound; }
    void animateIn() { animations++; }
  }

  private FrameLayout chip(String name) {
    FrameLayout chip = new FrameLayout(c);
    LinearLayout body = new LinearLayout(c);
    TextView label = new TextView(c);
    label.setText(name);
    body.addView(label);
    chip.addView(body);
    actions.addView(chip);
    return chip;
  }

  private int barrier(int direction, int margin) {
    Barrier bound = new Barrier(c);
    bound.setId(View.generateViewId());
    bound.setType(direction);
    bound.setMargin(margin);
    bound.setReferencedIds(new int[]{preview.getId()});
    root.addView(bound, new LayoutParams(-2, -2));
    return bound.getId();
  }

  @org.junit.Before public void inflateOosLayout() {
    preview.setId(View.generateViewId());
    border.setId(View.generateViewId());
    scroll.setId(View.generateViewId());
    scroll.addView(actions);
    actions.setOrientation(LinearLayout.VERTICAL);
    LayoutParams ap = new LayoutParams(0, -2);
    ap.startToStart = ap.topToBottom = border.getId();
    ap.bottomToBottom = 0;
    ap.horizontalBias = 0;
    ap.matchConstraintDefaultWidth = LayoutParams.MATCH_CONSTRAINT_PERCENT;
    ap.matchConstraintMaxWidth = -2;
    root.addView(scroll, ap);
    LayoutParams bp = new LayoutParams(0, 0);
    bp.startToStart = bp.bottomToBottom = 0;
    bp.endToEnd = barrier(Barrier.END, 4);
    bp.topToTop = barrier(Barrier.TOP, -4);
    root.addView(border, bp);
    LayoutParams pp = new LayoutParams(80, 80);
    pp.startToStart = pp.topToTop = pp.bottomToBottom = pp.endToEnd = border.getId();
    pp.setMargins(4, 4, 4, 4);
    preview.addView(text);
    preview.addView(hidden);
    preview.addView(image);
    text.setText("Shirasagi");
    hidden.setText("••••");
    hidden.setVisibility(View.GONE);
    image.setVisibility(View.GONE);
    root.addView(preview, pp);
  }

  private boolean apply() throws Exception {
    return ClipboardPreviewStyle.apply(new ClipboardPreviewStyle.Parts(preview, border, text, hidden,
        image, scroll, actions, share, remote), new ClipboardPreviewStyle.Constraints(LayoutParams.class));
  }

  private void layout(int width) {
    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY));
    root.layout(0, 0, width, 160);
  }

  public interface OutsideCheck { Object invoke(Object event); }

  private Rect onScreen(View view) {
    int[] xy = new int[2];
    view.getLocationOnScreen(xy);
    return new Rect(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
  }

  private void tap(View target, OutsideCheck monitor) {
    Rect chip = onScreen(target), window = onScreen(root);
    for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event = MotionEvent.obtain(0, action * 30L, action, chip.centerX(), chip.centerY(), 0);
      monitor.invoke(event);
      event.offsetLocation(-window.left, -window.top);
      assertTrue(root.dispatchTouchEvent(event));
      event.recycle();
    }
    ShadowLooper.idleMainLooper();
  }

  @Test public void shareAndRemoteUseTheirOwnListenersWithoutStartingOutsideDismissal() throws Exception {
    boolean[] exiting = {false};
    int[] clicks = {0, 0};
    share.setOnClickListener(v -> { if (!exiting[0]) clicks[0]++; });
    remote.setOnClickListener(v -> { if (!exiting[0]) clicks[1]++; });
    assertTrue(apply());
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      activity.get().setContentView(root);
      ShadowLooper.idleMainLooper();
      // The OOS outside check covers the preview and remote chip, missing Share.
      Object unit = new Object();
      OutsideCheck oos = value -> {
        MotionEvent event = (MotionEvent) value;
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
          Rect previewArea = onScreen(border), remoteArea = onScreen(remote);
          previewArea.inset(-12, -12);
          remoteArea.inset(-12, -12);
          int x = (int) event.getRawX(), y = (int) event.getRawY();
          if (!previewArea.contains(x, y) && !remoteArea.contains(x, y)) exiting[0] = true;
        }
        return unit;
      };
      tap(remote, oos);
      assertFalse(exiting[0]);
      assertArrayEquals(new int[]{0, 1}, clicks);
      tap(share, oos);
      assertTrue(exiting[0]);
      assertArrayEquals(new int[]{0, 1}, clicks);
      exiting[0] = false;
      OutsideCheck fixed = (OutsideCheck) new ClipboardPreviewStyle()
          .withActionRegion(OutsideCheck.class, oos, unit, scroll);
      tap(share, fixed);
      tap(remote, fixed);
      assertFalse(exiting[0]);
      assertArrayEquals(new int[]{1, 2}, clicks);
      remote.setVisibility(View.GONE);
      ShadowLooper.idleMainLooper();
      tap(share, fixed);
      assertArrayEquals(new int[]{2, 2}, clicks);
      MotionEvent outside = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 300, 100, 0);
      assertSame(unit, fixed.invoke(outside));
      assertTrue(exiting[0]);
      outside.recycle();
    }
  }

  @Test public void actionAreaTracksMovementAndStopsFilteringWhenMinimizedOrDetached() throws Exception {
    assertTrue(apply());
    Object inside = new Object(), forwarded = new Object();
    OutsideCheck original = value -> forwarded;
    OutsideCheck fixed = (OutsideCheck) new ClipboardPreviewStyle()
        .withActionRegion(OutsideCheck.class, original, inside, scroll);
    MotionEvent down;
    try (var activity = Robolectric.buildActivity(Activity.class).setup().visible()) {
      activity.get().setContentView(root);
      ShadowLooper.idleMainLooper();
      Rect bounds = onScreen(scroll);
      down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.right + 11, bounds.centerY(), 0);
      assertSame(inside, fixed.invoke(down));
      down.setAction(MotionEvent.ACTION_MOVE);
      assertSame(forwarded, fixed.invoke(down));
      down.setAction(MotionEvent.ACTION_DOWN);
      scroll.setTranslationX(-24);
      assertSame(forwarded, fixed.invoke(down));
      scroll.setTranslationX(0);
      Controller host = new Controller();
      host.minimize(true);
      assertSame(forwarded, fixed.invoke(down));
      host.minimize(false);
      assertSame(inside, fixed.invoke(down));
    }
    assertSame(forwarded, fixed.invoke(down));
    down.recycle();
  }

  @Test public void remoteChipIsOptionalAndDecorationsCanPrecedeTheLabel() throws Exception {
    actions.removeView(remote);
    LinearLayout body = (LinearLayout)share.getChildAt(0);
    body.addView(new View(body.getContext()), 0, new LinearLayout.LayoutParams(0, 0));
    View decoration = new View(share.getContext());
    share.addView(decoration, 0, new FrameLayout.LayoutParams(0, 0));
    assertTrue(ClipboardPreviewStyle.apply(new ClipboardPreviewStyle.Parts(preview, border, text, hidden,
        image, scroll, actions, share, null), new ClipboardPreviewStyle.Constraints(LayoutParams.class)));
    layout(411);
    assertEquals("Share", share.getContentDescription());
    assertEquals(View.VISIBLE, decoration.getVisibility());
    assertEquals(48, share.getWidth());
  }

  @Test public void shelfKeepsTheOriginalButtonsAndUsesThePreviewEnd() throws Exception {
    int[] clicks = {0};
    share.setOnClickListener(v -> clicks[0]++);
    assertTrue(apply());
    layout(411);
    assertEquals(80, preview.getWidth());
    assertTrue(preview.getClipToOutline());
    assertEquals(88, border.getWidth());
    assertEquals(14, 160 - border.getBottom());
    assertEquals(LinearLayout.HORIZONTAL, actions.getOrientation());
    assertEquals(12, scroll.getLeft());
    assertEquals(12, scroll.getLeft() + scroll.getPaddingStart() - border.getRight());
    assertNotNull(scroll.getBackground());
    assertNull(actions.getBackground());
    assertTrue(scroll.getRight() <= 411 - 8);
    assertEquals(48, share.getWidth());
    assertEquals(48, remote.getWidth());
    assertEquals(48, remote.getHeight());
    assertEquals("Send to device", remote.getContentDescription());
    assertTrue(remote.getLeft() > share.getRight());
    assertEquals("Share", share.getContentDescription());
    assertSame(actions, share.getParent());
    share.performClick();
    assertEquals(1, clicks[0]);
    assertEquals(View.GONE, hidden.getVisibility());
    Bitmap bitmap = Bitmap.createBitmap(411, 160, Bitmap.Config.ARGB_8888);
    bitmap.eraseColor(Color.GRAY);
    root.draw(new Canvas(bitmap));
    File dir = new File("build/screenshots");
    dir.mkdirs();
    try (FileOutputStream out = new FileOutputStream(new File(dir, "clipboard.png"))) {
      assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
    }
    bitmap.recycle();
  }

  @Test public void sensitivePreviewAndUnavailableActionsKeepTheirVisibility() throws Exception {
    text.setVisibility(View.GONE);
    hidden.setVisibility(View.VISIBLE);
    remote.setVisibility(View.GONE);
    assertTrue(apply());
    layout(320);
    assertEquals(View.GONE, text.getVisibility());
    assertEquals(View.GONE, remote.getVisibility());
    assertEquals(View.VISIBLE, hidden.getVisibility());
    assertEquals(164, scroll.getWidth());
    assertEquals(64, scroll.getHeight());
    assertFalse(apply());
  }

  @Test public void expandedShelfRestoresShareAfterEachOosResetAndKeepsRemoteOptional() throws Exception {
    int[] clicks = {0};
    share.setOnClickListener(v -> clicks[0]++);
    assertTrue(apply());
    for (String kind : new String[]{"TEXT", "IMAGE", "URI"}) {
      for (int visibility : new int[]{View.VISIBLE, View.GONE}) {
        remote.setVisibility(visibility);
        share.setVisibility(View.GONE);
        ClipboardPreviewStyle.restoreShare(share, kind, false);
        layout(320);
        assertEquals(View.VISIBLE, share.getVisibility());
        assertEquals(visibility, remote.getVisibility());
        assertTrue(share.performClick());
      }
    }
    assertEquals(6, clicks[0]);
  }

  @Test public void shareRequiresHostCallbackAndNonSensitiveSupportedContent() {
    share.setVisibility(View.GONE);
    ClipboardPreviewStyle.restoreShare(share, "TEXT", false);
    assertEquals(View.GONE, share.getVisibility());
    share.setOnClickListener(v -> fail());
    ClipboardPreviewStyle.restoreShare(share, "TEXT", true);
    ClipboardPreviewStyle.restoreShare(share, "OTHER", false);
    share.setEnabled(false);
    ClipboardPreviewStyle.restoreShare(share, "IMAGE", false);
    assertEquals(View.GONE, share.getVisibility());
  }

  @Test @Config(qualifiers = "w320dp-h720dp-night-mdpi")
  public void oneContinuousSurfaceBehindPreviewAndButtons() throws Exception {
    assertTrue(apply());
    layout(320);
    Bitmap bitmap = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888);
    root.draw(new Canvas(bitmap));
    // At the junction of two separate rounded surfaces there used to be a gap.
    assertEquals(255, Color.alpha(bitmap.getPixel(border.getRight(), 140)));
    assertEquals(255, Color.alpha(bitmap.getPixel(border.getRight() + 2, 144)));
    int x = scroll.getLeft() + scroll.getPaddingStart() + 24;
    int y = scroll.getTop() + scroll.getPaddingTop() + 24;
    assertNotEquals(bitmap.getPixel(x - 6, y), bitmap.getPixel(x + 2, y));
    File dir = new File("build/screenshots");
    dir.mkdirs();
    try (FileOutputStream out = new FileOutputStream(new File(dir, "clipboard-dark.png"))) {
      assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
    }
    bitmap.recycle();
  }

  @Test public void imeShowsOnlyTheCompactButtonAndTapRestoresTheOriginalConstraints() throws Exception {
    assertTrue(apply());
    Controller host = new Controller();
    var original = border.getLayoutParams();
    var background = border.getBackground();
    host.minimize(true);
    host.minimize(true);
    layout(411);
    assertEquals(View.GONE, scroll.getVisibility());
    assertEquals(View.GONE, preview.getVisibility());
    assertEquals(View.VISIBLE, border.getVisibility());
    assertEquals(12, border.getLeft());
    assertEquals(8, 160 - border.getBottom());
    assertEquals(72, border.getWidth());
    assertEquals(48, border.getHeight());
    assertNotNull(border.getContentDescription());
    Bitmap bitmap = Bitmap.createBitmap(411, 160, Bitmap.Config.ARGB_8888);
    root.draw(new Canvas(bitmap));
    ShelfPalette p = new ShelfPalette(c);
    for (int start : new int[]{24, 48}) {
      int pixels = 0;
      for (int y = 116; y < 140; y++) for (int x = start; x < start + 24; x++)
        if (bitmap.getPixel(x, y) == p.foreground) pixels++;
      assertTrue(pixels > 5);
    }
    assertEquals(0, bitmap.getPixel(120, 146));
    bitmap.recycle();
    assertTrue(border.performClick());
    assertEquals(1, host.interactions);
    assertFalse(host.mIsMinimized);
    host.whenBound.run();
    assertEquals(1, host.animations);
    layout(411);
    assertSame(original, border.getLayoutParams());
    assertSame(background, border.getBackground());
    assertFalse(border.isClickable());
    assertEquals(View.VISIBLE, scroll.getVisibility());
    assertEquals(88, border.getWidth());
    assertEquals(80, preview.getWidth());
  }

  @Test public void laterImeCloseExpandsOnceAndStaleImageOrDetachedWindowCannotAnimate() throws Exception {
    assertTrue(apply());
    Controller host = new Controller();
    host.minimize(true);
    root.attached = false;
    host.compact.keyboardClosed(host, root);
    assertTrue(host.mIsMinimized);
    root.attached = true;
    host.compact.keyboardClosed(host, root);
    host.compact.keyboardClosed(host, root);
    assertFalse(host.mIsMinimized);
    assertEquals(1, host.interactions);
    host.mClipboardModel = new Object();
    host.whenBound.run();
    assertEquals(0, host.animations);
  }

  @Test public void unfamiliarConstraintsLeaveTheOemLayoutAlone() throws Exception {
    ((LayoutParams) scroll.getLayoutParams()).topToBottom = -1;
    assertFalse(apply());
    assertSame(actions, scroll.getChildAt(0));
    assertEquals(LinearLayout.VERTICAL, actions.getOrientation());
    assertEquals(View.VISIBLE, share.getChildAt(0).getVisibility());
    assertNull(preview.getBackground());
  }
}

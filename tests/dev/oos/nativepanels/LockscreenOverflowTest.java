package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Notification;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.service.notification.StatusBarNotification;
import android.view.MotionEvent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-mdpi")
public class LockscreenOverflowTest {
  public static final class Env {
    boolean mDozing, mHideSensitive;
    float mDozeAmount, mFractionToShade;
  }
  public static final class ListView extends FrameLayout {
    final Env mAmbientState = new Env();
    final Extension mExt = new Extension();
    boolean keyguard = true;
    int mStatusBarState = 1;
    ListView(Context c) { super(c); }
    public boolean onKeyguard() { return keyguard; }
  }
  static final class Extension {
    final Center shadeTransitionControllerEx = new Center();
  }
  static final class Center {
    float rawFraction, notificationDragAmount;
    boolean closing;
    public boolean isAnimatingToCollapse() { return closing; }
    int opened;
    public void gotoShadeLockState(boolean animate, String reason, float velocity) {
      assertTrue(animate);
      assertEquals(0f, velocity, .01f);
      opened++;
    }
  }

  public static float getCurrProgress(View row) { return ((Row) row).applied; }
  public static final class Row extends View {
    boolean mOnKeyguard = true, mShowingPublic, headsUp;
    final Row mExpandableViewStateEx = this;
    float folded, applied, contentTranslation;
    int reads;
    Row(Context c, float folded) { super(c); this.folded = folded; }
    public Row getViewState() { return this; }
    public Row getEntry() { return this; }
    public StatusBarNotification getSbn() { return posted; }
    StatusBarNotification posted;
    public Row getIcons() { reads++; return this; }
    public ImageView getStatusBarIcon() {
      ImageView icon = new ImageView(getContext());
      icon.setImageDrawable(new ColorDrawable(Color.BLUE));
      return icon;
    }
    public float getNotificationStackedProgress() { return folded; }
    public Row getRowAnimationStateEx() { return this; }
    float stackedScale = 1;
    public Scale getRowScale(Object key) {
      assertEquals("key_stacked_notification", key);
      return new Scale(stackedScale);
    }
    public int getActualHeight() { return 100; }
    public float getTranslation() { return contentTranslation; }
    public boolean isHeadsUpState() { return headsUp; }
    public boolean isRemoved() { return false; }
  }
  public record Scale(float scale) { public float getScaleY() { return scale; } }

  private final Context app = RuntimeEnvironment.getApplication();
  private final ListView list = new ListView(app);
  private final LockscreenOverflow overflow = new LockscreenOverflow();
  private Row add(float folded, int top) {
    Row row = new Row(app, folded);
    list.addView(row);
    row.layout(18, 0, 393, 100);
    row.setTranslationY(top);
    return row;
  }

  @org.junit.Before public void setup() throws Exception {
    overflow.resolve(ListView.class, Row.class);
    list.layout(0, 0, 411, 891);
  }

  @Test public void pillUsesOnlyTheStackedRowsAndLeavesTheUnderlyingViewsIntact() throws Exception {
    Row first = add(0, 200), second = add(0, 310), top = add(.5f, 325), hidden = add(1, 344);
    hidden.mShowingPublic = true;
    LockscreenOverflow.Pill pill = overflow.begin(list);
    assertNotNull(pill);
    assertEquals(2, pill.count());
    assertEquals(416, pill.y(), .001f);
    assertFalse(overflow.replaces(list, first));
    assertFalse(overflow.replaces(list, second));
    assertTrue(overflow.replaces(list, top));
    assertTrue(overflow.replaces(list, hidden));
    assertEquals(1, top.reads);
    assertEquals(0, hidden.reads);
    Bitmap bitmap = Bitmap.createBitmap(411, 891, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    int save = canvas.getSaveCount();
    overflow.draw(canvas, pill);
    assertEquals(save, canvas.getSaveCount());
    assertNotEquals(Color.TRANSPARENT, bitmap.getPixel(40, 440));
    assertEquals(Color.TRANSPARENT, bitmap.getPixel(205, 440));
    bitmap.recycle();
    overflow.end();
    assertFalse(overflow.replaces(list, top));
    assertEquals(325, top.getTranslationY(), .001f);
    assertEquals(View.VISIBLE, hidden.getVisibility());
    assertSame(list, hidden.getParent());
    top.folded = hidden.folded = 0;
    assertNull(overflow.begin(list));
  }

  @Test public void dynamicStackAboveFingerprintCanSettleBelowHalfFold() throws Exception {
    Row anchor = add(0, 430), first = add(.18f, 512), second = add(.41f, 571);
    var pill = overflow.begin(list);
    assertNotNull(pill);
    assertEquals(2, pill.count());
    assertEquals(536, pill.y(), .01f);
    assertTrue(pill.x() + pill.width() < list.getWidth() / 2f - 48);
    assertFalse(overflow.replaces(list, anchor));
    assertTrue(overflow.replaces(list, first));
    assertTrue(overflow.replaces(list, second));
    overflow.end();
    first.setTranslationY(534);
    assertNull(overflow.begin(list));
    assertFalse(overflow.replaces(list, first));
    overflow.end();
    first.setTranslationY(512);
    list.mAmbientState.mFractionToShade = .2f;
    assertNotNull(overflow.begin(list));
    assertTrue(overflow.replaces(list, first));
    overflow.end();
  }

  @Test public void fingerprintBoundaryWithMediaAndACompressedButUncoveredRow() throws Exception {
    list.setPadding(0, 0, 0, 265);
    list.addView(new View(app)); // Keyguard media, outside the notification rows
    Row anchor = add(0, 420), first = add(0, 522);
    first.stackedScale = .95f;
    assertNull(overflow.begin(list)); // Compression alone is insufficient.
    overflow.end();
    Row second = add(.19f, 545), third = add(0, 551);
    second.stackedScale = .88f;
    third.stackedScale = .8f;
    var pill = overflow.begin(list);
    assertNotNull(pill);
    assertEquals(3, pill.count());
    assertEquals(526, pill.y(), .01f);
    assertTrue(pill.y() + pill.height() <= list.getHeight() - list.getPaddingBottom());
    assertFalse(overflow.replaces(list, anchor));
    assertTrue(overflow.replaces(list, first));
    assertTrue(overflow.replaces(list, second));
    assertTrue(overflow.replaces(list, third));
    overflow.end();
    list.mAmbientState.mFractionToShade = .3f;
    assertNotNull(overflow.begin(list));
    assertTrue(overflow.replaces(list, first));
    overflow.end();
    list.mAmbientState.mFractionToShade = 0;
    first.stackedScale = second.stackedScale = third.stackedScale = 1;
    second.folded = 0;
    second.setScaleY(.85f); // An ordinary animation must not count as a stack.
    assertNull(overflow.begin(list));
    assertFalse(overflow.replaces(list, second));
  }

  @Test public void sectionBlurResetIsConfinedToTheLockedStack() throws Exception {
    View header = new FrameLayout(app);
    var status = Reflect.field(ListView.class, "mStatusBarState");
    assertFalse(LockscreenOverflow.lockedHeader(header, status));
    list.addView(header);
    header.setAlpha(.75f);
    assertTrue(LockscreenOverflow.lockedHeader(header, status));
    list.mStatusBarState = 2;
    assertTrue(LockscreenOverflow.lockedHeader(header, status));
    assertEquals(.75f, header.getAlpha(), .01f);
    list.mStatusBarState = 0;
    assertFalse(LockscreenOverflow.lockedHeader(header, status));
  }

  @Test public void nativeDrawDuringShadeDragDozeHeadsUpSwipeAndUnlock() throws Exception {
    add(0, 300);
    Row row = add(.5f, 330);
    Env env = list.mAmbientState;
    env.mFractionToShade = .2f;
    assertNull(overflow.begin(list));
    env.mFractionToShade = 0;
    env.mDozeAmount = .4f;
    assertNull(overflow.begin(list));
    env.mDozeAmount = 0;
    env.mDozing = true;
    assertNull(overflow.begin(list));
    env.mDozing = false;
    row.headsUp = true;
    assertNull(overflow.begin(list));
    row.headsUp = false;
    row.setTranslationX(-12);
    assertNull(overflow.begin(list));
    row.setTranslationX(0);
    row.contentTranslation = 20;
    assertNull(overflow.begin(list));
    row.contentTranslation = 0;
    list.keyguard = false;
    assertNull(overflow.begin(list));
    list.keyguard = true;
    env.mHideSensitive = true;
    assertNotNull(overflow.begin(list));
    assertEquals(0, row.reads);
    overflow.end();
  }

  @Test public void noRowsAreSuppressedIfThePillCannotFitOrTheStackIsChanging() throws Exception {
    Row first = add(0, 765), edge = add(.5f, 780);
    assertNull(overflow.begin(list));
    assertFalse(overflow.replaces(list, edge));
    overflow.end();
    first.setTranslationY(300);
    add(0, 420);
    assertNull(overflow.begin(list));
    assertFalse(overflow.replaces(list, edge));
    overflow.end();
  }

  @Test public void publicSmallIconSurvivesRedactionWithoutUsingPrivateImages() {
    Icon icon = Icon.createWithResource(app, android.R.drawable.ic_menu_share);
    Notification n = new Notification.Builder(app, "demo").setSmallIcon(icon).build();
    assertSame(icon, LockscreenOverflow.smallIcon(n, true));
    Icon alternative = Icon.createWithResource(app, android.R.drawable.ic_menu_edit);
    n.publicVersion = new Notification.Builder(app, "demo").setSmallIcon(alternative).build();
    assertSame(alternative, LockscreenOverflow.smallIcon(n, true));
    assertSame(icon, LockscreenOverflow.smallIcon(n, false));
    n.visibility = Notification.VISIBILITY_SECRET;
    assertNull(LockscreenOverflow.smallIcon(n, false));
    assertNull(LockscreenOverflow.smallIcon(n, true));
    Notification photo = new Notification.Builder(app, "demo")
        .setSmallIcon(Icon.createWithBitmap(Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888))).build();
    assertNull(LockscreenOverflow.smallIcon(photo, true));
  }

  @Test public void progressFollowsTheMovingAnchorInBothDirectionsEvenWhenOosUnstacksEarly() throws Exception {
    Row first = add(0, 300), row = add(.5f, 320);
    var closed = overflow.begin(list);
    assertNotNull(closed);
    overflow.end();
    row.folded = 0;
    first.setTranslationY(280);
    for (float progress : new float[] {.15f, .35f, .58f, .35f, .15f}) {
      list.mAmbientState.mFractionToShade = progress;
      var current = overflow.begin(list);
      assertNotNull(current);
      assertTrue(overflow.replaces(list, row));
      assertTrue(current.y() >= 380 && current.y() < 386);
      Bitmap bitmap = Bitmap.createBitmap(411, 891, Bitmap.Config.ARGB_8888);
      overflow.draw(new Canvas(bitmap), current);
      int alpha = Color.alpha(bitmap.getPixel(30, 405));
      assertTrue(alpha > 0 && alpha < 255);
      if (progress == .35f) assertEquals(128, alpha, 1);
      bitmap.recycle();
      overflow.end();
    }
    list.mAmbientState.mFractionToShade = 1;
    assertNull(overflow.begin(list));
    assertFalse(overflow.replaces(list, row));
  }

  @Test public void lockedCenterClosesContinuouslyEvenWhenDragAndShadeStayHighUntilTheEnd() throws Exception {
    overflow.bindCenter(ListView.class, Extension.class, Center.class);
    Row first = add(0, 300), row = add(.5f, 320);
    var closed = overflow.begin(list);
    assertNotNull(closed);
    overflow.end();
    Center center = list.mExt.shadeTransitionControllerEx;
    list.keyguard = false;
    list.mStatusBarState = 2;
    row.folded = 0;
    row.mOnKeyguard = false;
    list.mAmbientState.mFractionToShade = 1;
    center.notificationDragAmount = 200;
    center.rawFraction = 1;
    assertNull(overflow.begin(list));
    overflow.end();
    Bitmap bitmap = Bitmap.createBitmap(411, 891, Bitmap.Config.ARGB_8888);
    int previous = -1;
    for (float fraction : new float[]{.63f, .54f, .35f, .16f, .07f, 0f}) {
      center.rawFraction = fraction;
      first.setTranslationY(300 - fraction * 100);
      var current = overflow.begin(list);
      assertNotNull(current);
      assertTrue(overflow.replaces(list, row));
      assertTrue(current.y() >= first.getY() + 100 && current.y() <= first.getY() + 106);
      bitmap.eraseColor(0);
      overflow.draw(new Canvas(bitmap), current);
      int alpha = Color.alpha(bitmap.getPixel(30, (int) current.y() + 24));
      assertTrue(alpha > previous);
      previous = alpha;
      overflow.end();
    }
    bitmap.recycle();
    assertEquals(255, previous);
    list.keyguard = true;
    list.mStatusBarState = 1;
    center.notificationDragAmount = 0;
    // OOS switches the bar state before updating the ambient state and rows.
    assertEquals(closed, overflow.begin(list));
    overflow.end();
    list.mAmbientState.mFractionToShade = 0;
    assertEquals(closed, overflow.begin(list));
    overflow.end();
    row.mOnKeyguard = true;
    row.folded = .5f;
    assertEquals(closed, overflow.begin(list));
    overflow.end();
    row.folded = 0;
    assertNull(overflow.begin(list));
  }

  @Test public void rowFoldsBeforeTheSpringAndStaysCoveredUntilKeyguardRebinds() throws Exception {
    overflow.bindCenter(ListView.class, Extension.class, Center.class);
    Reflect.field(LockscreenOverflow.class, "currentFold").set(overflow,
        getClass().getMethod("getCurrProgress", View.class));
    add(0, 300);
    Row row = add(.5f, 320);
    var closed = overflow.begin(list);
    assertNotNull(closed);
    overflow.end();
    // The target positions can change one traversal before the drag starts.
    row.folded = 0;
    assertNull(overflow.begin(list));
    overflow.end();
    list.keyguard = false;
    list.mStatusBarState = 2;
    row.mOnKeyguard = false;
    Center center = list.mExt.shadeTransitionControllerEx;
    center.rawFraction = 1;
    assertNull(overflow.begin(list));
    overflow.end();
    center.closing = true;
    row.folded = .5f;
    row.applied = .25f;
    var halfway = overflow.begin(list);
    assertNotNull(halfway);
    assertTrue(halfway.y() < closed.y());
    assertTrue(overflow.replaces(list, row));
    overflow.end();
    row.applied = .5f;
    for (int i = 0; i < 24; i++) {
      center.rawFraction = Math.max(0, 1 - i / 6f);
      if (i == 12) {
        center.closing = false;
        list.mStatusBarState = 1;
        list.keyguard = true;
      }
      assertEquals(closed, overflow.begin(list));
      assertTrue(overflow.replaces(list, row));
      overflow.end();
    }
    row.mOnKeyguard = true;
    assertEquals(closed, overflow.begin(list));
    overflow.end();
    row.folded = row.applied = 0;
    assertNull(overflow.begin(list));
  }

  @Test public void unlockDuringTheReturnSpringStopsClippingImmediately() throws Exception {
    overflow.bindCenter(ListView.class, Extension.class, Center.class);
    add(0, 300);
    Row row = add(.5f, 320);
    assertNotNull(overflow.begin(list));
    overflow.end();
    list.keyguard = false;
    list.mStatusBarState = 2;
    list.mExt.shadeTransitionControllerEx.rawFraction = .1f;
    assertNotNull(overflow.begin(list));
    overflow.end();
    list.mStatusBarState = 0;
    assertNull(overflow.begin(list));
    assertFalse(overflow.replaces(list, row));
  }

  private boolean touch(LockscreenNotificationCenter center, LockscreenOverflow.Pill pill,
      int action, int x, int y, long time) {
    MotionEvent event = MotionEvent.obtain(100, time, action, x, y, 0);
    try { return center.tap(list, event, pill); }
    finally { event.recycle(); }
  }

  @Test public void onlyAnIntactPillTapOpensTheNativeLockedCenter() throws Exception {
    var center = new LockscreenNotificationCenter(ListView.class, Extension.class, Center.class);
    var pill = LockscreenOverflow.place(2, 1, 411, 891, 400, 18, false, false);
    assertFalse(touch(center, pill, MotionEvent.ACTION_DOWN, 40, 420, 100));
    assertTrue(center.tracking());
    assertTrue(touch(center, pill, MotionEvent.ACTION_UP, 40, 422, 140));
    center.open(list);
    assertEquals(1, list.mExt.shadeTransitionControllerEx.opened);
    for (int event : new int[] {MotionEvent.ACTION_MOVE, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN}) {
      touch(center, pill, MotionEvent.ACTION_DOWN, 40, 420, 100);
      assertFalse(touch(center, pill, event, 40, 350, 150));
      assertFalse(touch(center, pill, MotionEvent.ACTION_UP, 40, 420, 180));
    }
    touch(center, pill, MotionEvent.ACTION_DOWN, 205, 420, 100);
    assertFalse(center.tracking());
    touch(center, pill, MotionEvent.ACTION_DOWN, 40, 420, 100);
    assertFalse(touch(center, pill, MotionEvent.ACTION_UP, 40, 420, 1200));
    list.mExt.shadeTransitionControllerEx.notificationDragAmount = 36f;
    assertEquals(.25f, center.progress(list), .001f);
    list.mExt.shadeTransitionControllerEx.rawFraction = .5f;
    assertEquals(.5f, center.progress(list), .001f);
    center.open(list);
    assertEquals(1, list.mExt.shadeTransitionControllerEx.opened);
  }

  @Test public void onlyUsesSpaceBesideTheSensorAndNeverClipsAtTheBottom() {
    for (int density : new int[]{1, 2, 4}) {
      int width = 360 * density;
      var left = LockscreenOverflow.place(8, density, width, 780 * density, 520 * density, 0, false, false);
      var right = LockscreenOverflow.place(8, density, width, 780 * density, 520 * density, 0, true, true);
      assertEquals(4, left.count());
      assertTrue(left.x() + left.width() <= width / 2f - 48 * density);
      assertEquals(width - left.x() - left.width(), right.x(), .001f);
      assertNull(LockscreenOverflow.place(2, density, width, 780 * density, 760 * density, 0, false, false));
    }
  }
}

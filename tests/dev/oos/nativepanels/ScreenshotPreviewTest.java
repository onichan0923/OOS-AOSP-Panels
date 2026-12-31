package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.ContentValues;
import android.database.MatrixCursor;
import android.os.Bundle;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.MotionEvent;
import java.time.Duration;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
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
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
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
  private final Layer window = new Layer(app);
  private final Panel panel = new Panel(app);
  private final LinearLayout actions = new LinearLayout(app);
  public static final class Panel extends LinearLayout {
    Picker switchView;
    Panel(Context context) { super(context); }
    public Picker getSwitchView() { return switchView; }
  }
  public static final class Picker extends FrameLayout {
    private final java.util.List<Target> icons = new java.util.ArrayList<>(
        java.util.List.of(new Target(3, false), new Target(48, true)));
    final RectF current = new RectF(icons.get(0).b);
    Picker(Context context) { super(context); }
    public java.util.List<Target> getIconList() { return icons; }
    public RectF getCurSelect() { return new RectF(current); }
  }

  // SwitchPreviewView keeps each target's hit area, icon box and two local paths.
  static final class Target {
    final RectF b, c;
    final Path f = new Path(), h = new Path();
    Target(float start, boolean floating) {
      b = new RectF(start, 3, start + 45, 45);
      c = new RectF(b.centerX() - 10, 14, b.centerX() + 10, 34);
      f.addRoundRect(5, 0, 15, 20, 2, 2, Path.Direction.CW);
      h.addRoundRect(floating ? new RectF(7, 3, 13, 12) : new RectF(5, 0, 15, 20), 2, 2, Path.Direction.CW);
    }
  }
  private final FrameLayout image = new FrameLayout(app);
  private final Button share = new Button(app), longer = new Button(app), collect = new Button(app);
  private final ScreenshotPreview.Buttons buttons = new ScreenshotPreview.Buttons(share, longer, collect, null, null);
  private final LinearLayout picker = new LinearLayout(app);

  @Test public void newShelfUsesInstalledResourcesEvenWhenTheScopedProcessHasOldApkInfo() {
    Context host = new android.content.ContextWrapper(app) {
      @Override public String getPackageName() { return ScreenshotPreview.PACKAGE; }
    };
    ApplicationInfo previous = ShelfIcon.module;
    try {
      ApplicationInfo obsolete = new ApplicationInfo();
      obsolete.packageName = "deleted.module";
      obsolete.sourceDir = obsolete.publicSourceDir = "/removed/base.apk";
      ShelfIcon.module = obsolete;
      ShelfPalette shelf = new ShelfPalette(host);
      for (ShelfIcon icon : ShelfIcon.values()) assertNotNull(icon.load(shelf));
      assertEquals(app.getString(R.string.screenshot_trash), shelf.resources().getString(R.string.screenshot_trash));
    } finally { ShelfIcon.module = previous; }
  }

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
    assertEquals(0, actions.getLeft());
    assertEquals(panel.getWidth(), actions.getWidth());
    assertEquals(12, actions.getLeft() + collect.getLeft() - image.getRight());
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
    assertEquals(shelf.colors.surface, bitmap.getPixel(panel.getLeft() + 2, 268));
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
    assertEquals(actions.getPaddingLeft(), longer.getLeft());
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
    assertEquals(173, image.getWidth());
    assertEquals(80, image.getHeight());
    assertEquals(View.GONE, longer.getVisibility());
    assertEquals(48, share.getWidth());
  }

  @Test public void shortLandscapeCaptureGrowsAboveTheRowAndRespectsRebinding() {
    image.setLayoutParams(new LinearLayout.LayoutParams(84, 38));
    var binding = ScreenshotTrash.Binding.resolve(Layer.class);
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 891, binding, true);
    assertNotNull(shelf);
    measure(891);
    assertEquals(177, image.getWidth());
    assertEquals(80, image.getHeight());
    assertTrue(image.getTop() < actions.getTop());
    assertEquals(12, collect.getLeft() - image.getRight());
    assertEquals(48, shelf.trash.getWidth());
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, 376, binding, true));
    measure(376);
    assertEquals(100, image.getWidth());
    assertEquals(45, image.getHeight());
    assertEquals(48, shelf.trash.getWidth());
    assertEquals(View.VISIBLE, shelf.trash.getVisibility());
    assertTrue(panel.getRight() <= 360);
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, 891, binding, true));
    measure(891);
    assertEquals(177, image.getWidth());
    assertEquals(80, image.getHeight());
    image.setLayoutParams(new LinearLayout.LayoutParams(84, 185));
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, 891, binding, true));
    measure(891);
    assertEquals(84, image.getWidth());
    assertEquals(185, image.getHeight());
  }

  @Test public void multiWindowKeepsTheNativePickerAndFitsTheActionsInTheSameRow() {
    actions.removeView(picker);
    Picker split = panel.switchView = new Picker(app);
    actions.addView(split, 0, new LinearLayout.LayoutParams(-1, 40));
    collect.setVisibility(View.GONE);
    longer.setVisibility(View.GONE);
    int[] taps = {0, 0};
    split.setOnClickListener(v -> taps[0]++);
    share.setOnClickListener(v -> taps[1]++);
    var binding = ScreenshotTrash.Binding.resolve(Layer.class);
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 411, binding, false);
    assertNotNull(shelf);
    measure(411);
    assertSame(actions, split.getParent());
    assertEquals(shelf.colors.accent, shelf.border);
    assertEquals(96, split.getWidth());
    assertEquals(48, split.getHeight());
    assertEquals(8, share.getLeft() - split.getRight());
    assertEquals(8, shelf.trash.getLeft() - share.getRight());
    assertEquals(View.VISIBLE, shelf.trash.getVisibility());
    assertTrue(split.performClick());
    assertTrue(share.performClick());
    assertArrayEquals(new int[]{1, 1}, taps);
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, 320, binding, false));
    measure(320);
    assertEquals(View.GONE, shelf.trash.getVisibility());
    assertEquals(48, share.getWidth());
    assertTrue(panel.getRight() <= 304);
    split.setVisibility(View.GONE);
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, 320, binding, false));
    assertEquals(shelf.colors.surface, shelf.border);
    measure(320);
    assertEquals(actions.getPaddingLeft(), share.getLeft());
    assertEquals(View.VISIBLE, shelf.trash.getVisibility());
  }

  @Test public void bottomOfTheRaisedPreviewStillReceivesTapsAboveTheActionSurface() {
    int[] taps = {0};
    image.setOnClickListener(v -> taps[0]++);
    action(new Media());
    float x = image.getX() + image.getWidth() / 2f;
    float y = image.getBottom() - 12;
    assertTrue(y > actions.getY());
    for (int what : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event = MotionEvent.obtain(1, 2, what, x, y, 0);
      assertTrue(panel.dispatchTouchEvent(event));
      event.recycle();
    }
    shadowOf(Looper.getMainLooper()).idle();
    assertEquals(1, taps[0]);
  }

  @Test public void pickerUsesNativeSelectionAndTargetsInLightMode() throws Exception {
    checkPicker(false);
  }

  @Test @Config(qualifiers = "w411dp-h891dp-night-mdpi")
  public void pickerUsesNativeSelectionAndTargetsInDarkMode() throws Exception {
    checkPicker(true);
  }

  private void checkPicker(boolean dark) throws Exception {
    Picker view = new Picker(app);
    view.layout(0, 0, 96, 48);
    ScreenshotPicker style = ScreenshotPicker.bind(view, new ShelfPalette(app));
    assertNotNull(style);
    int selected = app.getColor(dark ? android.R.color.system_secondary_dark : android.R.color.system_secondary_light);
    int idle = app.getColor(dark ? android.R.color.system_secondary_container_dark
        : android.R.color.system_secondary_container_light);
    Bitmap frame = Bitmap.createBitmap(96, 144, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(frame);
    assertTrue(style.draw(canvas));
    assertEquals(selected, frame.getPixel(10, 24));
    assertEquals(idle, frame.getPixel(85, 24));
    assertEquals(0, frame.getPixel(47, 24));
    assertEquals(0, frame.getPixel(48, 24));
    assertEquals(0, frame.getPixel(43, 4));
    assertEquals(idle, frame.getPixel(53, 4));
    view.current.offset(22.5f, 0);
    canvas.translate(0, 48);
    assertTrue(style.draw(canvas));
    assertEquals(frame.getPixel(10, 72), frame.getPixel(85, 72));
    assertNotEquals(selected, frame.getPixel(10, 72));
    view.current.set(view.icons.get(1).b);
    canvas.translate(0, 48);
    assertTrue(style.draw(canvas));
    assertEquals(idle, frame.getPixel(10, 120));
    assertEquals(selected, frame.getPixel(85, 120));
    assertEquals(0, frame.getPixel(53, 100));
    File dir = new File("build/screenshots");
    dir.mkdirs();
    try (var out = new FileOutputStream(new File(dir, "capture-picker-" + (dark ? "dark" : "light") + ".png"))) {
      frame.compress(Bitmap.CompressFormat.PNG, 100, out);
    }
    var down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 60, 24, 0);
    style.touch(down);
    assertTrue(style.draw(canvas));
    assertNotEquals(selected, frame.getPixel(85, 120));
    down.setAction(MotionEvent.ACTION_CANCEL);
    style.touch(down);
    down.recycle();
    assertTrue(style.draw(canvas));
    assertEquals(selected, frame.getPixel(85, 120));
    view.icons.get(1).h.rewind();
    assertFalse(style.draw(canvas));
    view.icons.set(1, new Target(48, false));
    assertFalse(style.matches(view));
    assertFalse(style.draw(canvas));
    frame.recycle();
  }

  @Test public void editFadesTheActionContainerAndBorderOnceWithoutMovingTheThumbnail() {
    var trash = action(new Media());
    var shelf = (ScreenshotPreview.Shelf)actions.getBackground();
    int[] border = {0};
    float y = actions.getY();
    var fade = shelf.motion.edit(color -> border[0] = color);
    assertSame(fade, shelf.motion.edit(color -> fail()));
    assertEquals(300, fade.getDuration());
    fade.setCurrentPlayTime(150);
    // ColorOS starts a second menu animation after the editor launches.
    share.setAlpha(.24f);
    longer.setAlpha(.5f);
    actions.getViewTreeObserver().dispatchOnPreDraw();
    assertTrue(actions.getAlpha() > 0f && actions.getAlpha() < .25f);
    assertEquals(Math.round(actions.getAlpha() * 255), android.graphics.Color.alpha(border[0]));
    assertEquals(255, shelf.getAlpha());
    for (View v : new View[]{longer, share, trash, image}) assertEquals(1f, v.getAlpha(), 0f);
    assertFalse(trash.isEnabled());
    assertEquals(y, actions.getY(), 0f);
    fade.end();
    actions.getViewTreeObserver().dispatchOnPreDraw();
    assertEquals(0f, actions.getAlpha(), 0f);
    assertEquals(0, android.graphics.Color.alpha(border[0]));
    assertEquals(1f, image.getAlpha(), 0f);
    assertEquals(1f, panel.getAlpha(), 0f);
  }

  @Test public void editorTakingThePreviewKeepsAllThreeActionsInPlace() {
    checkEditorHandoff(411);
  }

  @Test public void editorTakingThePreviewKeepsTheRightAnchoredPickerInPlace() {
    ((FrameLayout.LayoutParams) panel.getLayoutParams()).gravity = android.view.Gravity.BOTTOM | android.view.Gravity.END;
    image.setLayoutParams(new LinearLayout.LayoutParams(164, 76));
    actions.removeView(picker);
    panel.switchView = new Picker(app);
    actions.addView(panel.switchView, 0, new LinearLayout.LayoutParams(-1, 40));
    longer.setVisibility(View.GONE);
    checkEditorHandoff(891);
  }

  private Rect boundsInWindow(View view) {
    Rect bounds = new Rect();
    view.getDrawingRect(bounds);
    window.offsetDescendantRectToMyCoords(view, bounds);
    return bounds;
  }

  private void checkEditorHandoff(int width) {
    var binding = ScreenshotTrash.Binding.resolve(Layer.class);
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, width, binding, false);
    measure(width);
    View first = panel.switchView == null ? longer : panel.switchView;
    Rect panelBounds = boundsInWindow(panel), rowBounds = boundsInWindow(actions);
    Rect firstBounds = boundsInWindow(first), shareBounds = boundsInWindow(share), trashBounds = boundsInWindow(shelf.trash);
    var fade = shelf.motion.edit(color -> {});
    fade.setCurrentPlayTime(80);
    float alpha = actions.getAlpha();
    assertTrue(alpha > 0f && alpha < .5f);
    // OOS 17.11.10 hides the preview at the start of its editor animation.
    image.setVisibility(View.GONE);
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, width, binding, false));
    measure(width);
    assertEquals(panelBounds, boundsInWindow(panel));
    assertEquals(rowBounds, boundsInWindow(actions));
    assertEquals(firstBounds, boundsInWindow(first));
    assertEquals(shareBounds, boundsInWindow(share));
    assertEquals(trashBounds, boundsInWindow(shelf.trash));
    assertEquals(View.INVISIBLE, image.getVisibility());
    assertEquals(alpha, actions.getAlpha(), .001f);
    fade.end();
    assertEquals(0f, actions.getAlpha(), 0f);
  }

  @Test public void hidingPreviewOutsideEditorDoesNotReserveSpace() {
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 411);
    measure(411);
    image.setVisibility(View.GONE);
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, buttons, 411));
    measure(411);
    assertEquals(View.GONE, image.getVisibility());
  }

  @Test public void otherHostFadesStillRestoreTrashAndSurfaceWithHostButtons() {
    var trash = action(new Media());
    var shelf = (ScreenshotPreview.Shelf)actions.getBackground();
    for (float progress : new float[]{1f, .85f, .5f, 0f, .2f, 1f}) {
      share.setAlpha(progress);
      actions.getViewTreeObserver().dispatchOnPreDraw();
      assertEquals(progress, trash.getAlpha(), .001f);
      assertEquals(Math.round(progress * 255), shelf.getAlpha());
      assertEquals(progress > 0, trash.isEnabled());
    }
    Bitmap frame = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
    for (TextView button : new TextView[]{longer, share, trash}) {
      if (button != trash) button.getBackground().setState(
          new int[]{android.R.attr.state_enabled, android.R.attr.state_focused});
      button.getBackground().jumpToCurrentState();
      button.draw(new Canvas(frame));
      assertEquals(shelf.colors.accent, frame.getPixel(8, 24));
    }
    frame.recycle();
  }

  @Test public void optionalButtonsAndDecorationsDoNotDisableThePreviewOrItsMotion() {
    View decoration = new View(app);
    panel.addView(decoration, 0, new LinearLayout.LayoutParams(0, 0));
    actions.removeView(collect);
    Button regional = new Button(app);
    regional.setText("Extract");
    actions.addView(regional, 0, new LinearLayout.LayoutParams(80, 42));
    var known = new ScreenshotPreview.Buttons(share, longer, null, null, null);
    var shelf = ScreenshotPreview.apply(panel, image, actions, known, 411);
    assertNotNull(shelf);
    assertSame(shelf, ScreenshotMotion.shelf(panel));
    assertSame(image, shelf.preview);
    measure(411);
    assertEquals(80, regional.getWidth());
    assertEquals("Extract", regional.getText().toString());
    assertEquals("Share", share.getContentDescription());
    assertSame(shelf, ScreenshotPreview.apply(panel, image, actions, known, 411));
  }

  @Test public void narrowWindowsUnknownPickersAndUnboundPreviewsKeepOosLayout() {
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

  @Test public void second171110UsesMatchingClickAndDismissMethods() throws Exception {
    class OtherLayer extends FrameLayout {
      public Request n = new Request();
      boolean exiting;
      int exits;
      OtherLayer(Context context) { super(context); }
      public void setNotTouchableWhenExit(boolean value) { exiting = value; }
      public void j(View target) {}
      public void q(boolean animate) { if (animate && exiting) exits++; }
    }
    assertFalse(ScreenshotPreview.alternateActions(Layer.class));
    assertTrue(ScreenshotPreview.alternateActions(OtherLayer.class));
    var layer = new OtherLayer(RuntimeEnvironment.getApplication());
    var binding = ScreenshotTrash.Binding.resolve(OtherLayer.class);
    assertNotNull(binding);
    assertSame(layer.n, binding.request(layer));
    binding.dismiss(layer);
    assertEquals(1, layer.exits);
  }

  @Test public void namedCallbacksAndPrivate17710RequestUseThePublishedCaptureOnly() throws Exception {
    class Data {
      private Bitmap d;
      private final Capture f = new Capture();
      private final Object g = new Object();
      private final Mapper Z = new Mapper();
    }
    class NamedLayer extends FrameLayout {
      private final Data screenshotRequest = new Data();
      boolean exiting, dismissed;
      NamedLayer() { super(app); }
      public void setNotTouchableWhenExit(boolean value) { exiting = value; }
      public void onClickWidget(View target) {}
      public boolean startDismiss(boolean exit) { return dismissed = exiting && exit; }
    }
    var layer = new NamedLayer();
    var binding = ScreenshotTrash.Binding.resolve(NamedLayer.class);
    assertNotNull(binding);
    Data request = layer.screenshotRequest;
    assertSame(request, binding.request(layer));
    request.f.l = new SavedFile();
    request.f.l.g = Uri.parse("content://media/external/images/media/11");
    assertNull(binding.item(request));
    request.Z.b = Uri.parse("content://media/external/images/media/12");
    assertEquals(request.Z.b, binding.item(request));
    binding.dismiss(layer);
    assertTrue(layer.dismissed);
    assertEquals("onClickWidget", ScreenshotMotion.widgetMethod(NamedLayer.class, "onClickWidget", "k", View.class).getName());
  }

  @Test public void ambiguousCaptureDataCannotEnableDelete() {
    class Ambiguous extends Request { private Capture f; }
    class Variant extends Layer {
      private Ambiguous screenshotRequest;
      Variant() { super(app); }
      public boolean startDismiss(boolean exit) { return true; }
    }
    assertNull(ScreenshotTrash.Binding.resolve(Variant.class));
  }

  public static class Layer extends FrameLayout {
    Layer(Context context) { super(context); }
    public Request n = new Request();
    boolean exiting;
    int exits;
    public void setNotTouchableWhenExit(boolean value) { exiting = value; }
    public void s(boolean animate) {
      assertTrue(animate && exiting);
      exits++;
      removeAllViews();
    }
  }
  public static class Request { public Bitmap d; public Capture g; public Mapper c0; }
  public static class Mapper { public volatile Uri b; }
  public static class Capture { public Bitmap a; public android.graphics.Rect b; public Uri o; public SavedFile l; }
  public static class SavedFile { public Uri g; }

  private static final class Media extends android.content.ContentProvider {
    final LinkedBlockingQueue<Uri> updates = new LinkedBlockingQueue<>();
    final LinkedBlockingQueue<Uri> reads = new LinkedBlockingQueue<>();
    final LinkedBlockingQueue<Uri> confirmations = new LinkedBlockingQueue<>();
    @Override public Bundle call(String method, String arg, Bundle extras) {
      assertEquals("create_trash_request", method);
      android.content.ClipData data = extras.getParcelable("clip_data");
      ContentValues values = extras.getParcelable("content_values");
      assertEquals(Boolean.TRUE, values.getAsBoolean("is_trashed"));
      assertEquals(1, data.getItemCount());
      Bundle reply = new Bundle();
      reply.putParcelable("result", android.app.PendingIntent.getActivity(getContext(), 0,
          new android.content.Intent(getContext(), android.app.Activity.class),
          android.app.PendingIntent.FLAG_IMMUTABLE));
      confirmations.add(data.getItemAt(0).getUri());
      return reply;
    }
    volatile boolean pending, trashed, ignore, flagOnly;
    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public android.database.Cursor query(Uri uri, String[] projection, String selection,
        String[] args, String sort) { throw new AssertionError(); }
    @Override public android.database.Cursor query(Uri uri, String[] projection, Bundle args,
        android.os.CancellationSignal cancel) {
      assertEquals(MediaStore.MATCH_INCLUDE, args.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED));
      assertEquals(MediaStore.MATCH_INCLUDE, args.getInt(MediaStore.QUERY_ARG_MATCH_PENDING));
      assertArrayEquals(new String[]{"is_pending", "is_trashed", "_data"}, projection);
      MatrixCursor result = new MatrixCursor(projection);
      result.addRow(new Object[]{pending ? 1 : 0, trashed ? 1 : 0,
          trashed && !flagOnly ? "/Pictures/.trashed-12345-test.png" : "/Pictures/test.png"});
      reads.add(uri);
      return result;
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new AssertionError(); }
    @Override public int delete(Uri uri, String where, String[] args) { throw new AssertionError(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) {
      throw new AssertionError();
    }
    @Override public int update(Uri uri, ContentValues values, Bundle options) {
      assertTrue(options.getBoolean("android:query-arg-allow-movement"));
      assertEquals(MediaStore.MATCH_EXCLUDE, options.getInt(MediaStore.QUERY_ARG_MATCH_PENDING));
      assertEquals(MediaStore.MATCH_INCLUDE, options.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED));
      assertEquals(1, values.size());
      assertEquals(Integer.valueOf(1), values.getAsInteger("is_trashed"));
      assertFalse(pending);
      trashed = !ignore;
      updates.add(uri);
      return 1;
    }
  }

  private ScreenshotTrash action(Media media) {
    android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
    info.authority = MediaStore.AUTHORITY;
    media.attachInfo(app, info);
    org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media", media);
    var binding = ScreenshotTrash.Binding.resolve(Layer.class);
    var shelf = ScreenshotPreview.apply(panel, image, actions, buttons, 411, binding, true);
    measure(411);
    Robolectric.buildActivity(android.app.Activity.class).setup().visible().get().setContentView(window);
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    return shelf.trash;
  }

  @Test public void tapClosesNowAndTrashesOnlyTheOriginalSaveAfterDetach() throws Exception {
    Media media = new Media();
    Capture original = window.n.g = new Capture();
    ScreenshotTrash trash = action(media);
    assertTrue(trash.isAttachedToWindow());
    for (int what : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
      MotionEvent event = MotionEvent.obtain(1, 2, what, 20, 20, 0);
      assertTrue(trash.dispatchTouchEvent(event));
      event.recycle();
    }
    shadowOf(Looper.getMainLooper()).idle();
    assertFalse(trash.isAttachedToWindow());
    assertEquals(1, window.exits);
    assertTrue(media.updates.isEmpty());
    window.n = new Request();
    window.n.g = new Capture();
    window.n.g.o = Uri.parse("content://media/external/images/media/92");
    original.l = new SavedFile();
    original.l.g = Uri.parse("content://media/external/images/media/91");
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
    assertEquals(original.l.g, media.updates.poll(3, TimeUnit.SECONDS));
    assertEquals(1, window.exits);
  }

  @Test public void pendingImageRetriesOnlyThePinnedItemAndNeverClosesAnotherShelf() throws Exception {
    Media media = new Media();
    media.pending = true;
    Capture original = window.n.g = new Capture();
    Mapper mapper = window.n.c0 = new Mapper();
    Uri item = mapper.b = Uri.parse("content://media/external_primary/images/media/8");
    var trash = action(media);
    trash.performClick();
    trash.performClick();
    assertEquals(item, media.reads.poll(3, TimeUnit.SECONDS));
    assertTrue(media.updates.isEmpty());
    mapper.b = original.o = Uri.parse("content://media/external_primary/images/media/9");
    media.pending = false;
    for (int i = 0; i < 12 && media.updates.isEmpty(); i++) {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
      if (media.updates.peek() == null) Thread.sleep(10);
    }
    assertEquals(item, media.updates.poll());
    assertEquals(1, window.exits);
  }

  @Test public void ignoresThePreliminaryInsertAndUsesTheCompletedRequestOnly() throws Exception {
    Media media = new Media();
    Mapper original = window.n.c0 = new Mapper();
    window.n.g = new Capture();
    window.n.g.o = Uri.parse("content://media/external/images/media/41");
    action(media).performClick();
    window.n = new Request();
    window.n.c0 = new Mapper();
    window.n.c0.b = Uri.parse("content://media/external/images/media/43");
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
    assertTrue(media.reads.isEmpty());
    original.b = Uri.parse("content://media/external/images/media/42");
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
    assertEquals(original.b, media.updates.poll(3, TimeUnit.SECONDS));
    assertEquals(original.b, media.reads.poll(3, TimeUnit.SECONDS));
    assertEquals(original.b, media.reads.poll(3, TimeUnit.SECONDS));
    assertEquals(1, window.exits);
  }

  @Test public void ignoredUpdateRequestsConfirmationForTheSameScreenshotOnly() throws Exception {
    Media media = new Media();
    media.ignore = true;
    Uri item = Uri.parse("content://media/external/images/media/91");
    Mapper original = window.n.c0 = new Mapper();
    original.b = item;
    action(media).performClick();
    assertEquals(item, media.confirmations.poll(3, TimeUnit.SECONDS));
    assertEquals(1, window.exits);
    assertFalse(media.trashed);
  }

  @Test public void providerRowCountAloneDoesNotConfirmTrash() {
    Media media = new Media();
    action(media);
    Uri item = Uri.parse("content://media/external/images/media/90");
    media.ignore = true;
    assertEquals(ScreenshotTrash.Result.VISIBLE, ScreenshotTrash.trash(app.getContentResolver(), item));
    media.ignore = false;
    media.flagOnly = true;
    assertEquals(ScreenshotTrash.Result.UNMOVED, ScreenshotTrash.trash(app.getContentResolver(), item));
    media.flagOnly = false;
    media.trashed = false;
    assertEquals(ScreenshotTrash.Result.TRASHED, ScreenshotTrash.trash(app.getContentResolver(), item));
    assertEquals(3, media.updates.size());
  }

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
    assertEquals(actions.getPaddingLeft(), longer.getLeft());
    assertEquals(View.VISIBLE, shelf.trash.getVisibility());
    ScreenshotPreview.apply(panel, image, actions, buttons, 411, null, false);
    measure(411);
    assertEquals(View.GONE, shelf.trash.getVisibility());
    assertEquals(share.getRight() + actions.getPaddingRight(), actions.getWidth());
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
      assertTrue(settings.getBoolean(CombinedQsSettings.HIDE_MIND_SPACE));
      assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.SHOW_DELETE, true));
      assertTrue(provider.call(key, null, null).getBoolean(CombinedQsSettings.SHOW_DELETE));
      assertTrue(provider.call(key, null, null).getBoolean(CombinedQsSettings.HIDE_MIND_SPACE));
      assertTrue(CombinedQsSettings.setEnabled(app, CombinedQsSettings.HIDE_MIND_SPACE, false));
      assertFalse(provider.call(key, null, null).getBoolean(CombinedQsSettings.HIDE_MIND_SPACE, true));
      provider.call(key, "TRASHED", null);
      assertEquals("\nScreenshot bin: MOVED", ScreenshotSettingsProvider.diagnostic(app));
      assertThrows(IllegalArgumentException.class, () -> provider.call(key, "file:///private", null));
      assertThrows(IllegalArgumentException.class, () -> provider.call(CombinedQsSettings.LAUNCHER_ICONS, null, null));
      ShadowBinder.setCallingUid(10612);
      assertThrows(SecurityException.class, () -> provider.call(key, null, null));
      assertThrows(SecurityException.class, () -> provider.call(key, "FAILED", null));
    } finally { ShadowBinder.reset(); }
  }
}

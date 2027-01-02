package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.text.LineBreakConfig;
import android.text.Layout;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textview.MaterialTextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "zh-rTW-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenTest {
  private static void openPage(View root, SettingsPage page) {
    View item = root.findViewWithTag(page);
    assertTrue(page.name(), item.isShown());
    assertTrue(item.performClick());
    settlePage();
  }

  private static void settlePage() {
    ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS);
  }

  @Test @Config(qualifiers = "ja-rJP-w411dp-h891dp-xhdpi")
  public void shapePickerShowsTwoRowsWithFourChoices() throws Exception {
    checkShapePicker("shape", LauncherIconShape.GHOSTISH);
  }

  @Test @Config(qualifiers = "ja-rJP-w360dp-h800dp-night-xhdpi")
  public void shapePickerFitsNarrowDarkScreen() throws Exception {
    checkShapePicker("shape-dark", LauncherIconShape.COOKIE_4);
  }

  private static Bitmap drawShape(View tile) {
    Bitmap image = Bitmap.createBitmap(tile.getWidth(), tile.getHeight(), Bitmap.Config.ARGB_8888);
    tile.draw(new Canvas(image));
    return image;
  }

  @Test @Config(qualifiers = "ja-rJP-w411dp-h891dp-xhdpi")
  public void homeLogoFollowsOnlySavedShapesAndDefaultsToCircle() throws Exception {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      settlePage();
      View root = screen.get().getWindow().getDecorView();
      View logo = root.findViewWithTag("home_logo");
      Bitmap circle = drawShape(logo);
      assertLogoMask(circle, LauncherIconShape.CIRCLE);
      assertEquals(LauncherIconShape.SYSTEM, LauncherIconShape.read(screen.get()));
      String[] labels = screen.get().getResources().getStringArray(R.array.launcher_shapes);
      ViewGroup row = root.findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE);
      for (LauncherIconShape shape : LauncherIconShape.values()) {
        if (shape == LauncherIconShape.SYSTEM) continue;
        Bitmap before = drawShape(logo);
        openPage(root, SettingsPage.LAUNCHER);
        Bitmap icon = drawShape(row.getChildAt(0));
        row.performClick();
        AlertDialog picker = (AlertDialog)ShadowDialog.getLatestDialog();
        picker.getWindow().getDecorView().findViewWithTag(shape).performClick();
        assertTrue(before.sameAs(drawShape(logo)));
        picker.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        settlePage();
        assertNotNull(findText(row, labels[shape.ordinal()]));
        assertTrue(shape.name(), icon.sameAs(drawShape(row.getChildAt(0))));
        if (shape == LauncherIconShape.COOKIE_7) captureLayout(root, "settings-shape-ja.png");
        screen.get().getOnBackPressedDispatcher().onBackPressed();
        settlePage();
        assertTrue(logo.isShown());
        assertLogoMask(drawShape(logo), shape);
        if (shape == LauncherIconShape.COOKIE_7) captureLayout(root, "home-cookie-ja.png");
      }
      screen.recreate();
      settlePage();
      root = screen.get().getWindow().getDecorView();
      logo = root.findViewWithTag("home_logo");
      assertLogoMask(drawShape(logo), LauncherIconShape.GHOSTISH);
      openPage(root, SettingsPage.LAUNCHER);
      root.findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE).performClick();
      AlertDialog picker = (AlertDialog)ShadowDialog.getLatestDialog();
      picker.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
      picker.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      settlePage();
      screen.get().getOnBackPressedDispatcher().onBackPressed();
      settlePage();
      assertTrue(circle.sameAs(drawShape(logo)));
      assertEquals(LauncherIconShape.SYSTEM, LauncherIconShape.read(screen.get()));
    }
  }

  private static void assertLogoMask(Bitmap logo, LauncherIconShape shape) {
    int size = logo.getWidth();
    Bitmap mask = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(mask);
    canvas.scale(size / LauncherIconShape.SIZE, size / LauncherIconShape.SIZE);
    canvas.drawPath(shape.mask(), new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG));
    for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
      int expected = Color.alpha(mask.getPixel(x, y));
      if (expected == 0 || expected == 255)
        assertEquals(shape.name(), expected, Color.alpha(logo.getPixel(x, y)));
    }
  }

  @Test public void shapePickerOutlinesFollowTheConcaveEdges() {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      openPage(screen.get().getWindow().getDecorView(), SettingsPage.LAUNCHER);
      screen.get().getWindow().getDecorView().findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE).performClick();
      ShadowLooper.idleMainLooper();
      View decor = ShadowDialog.getLatestDialog().getWindow().getDecorView();
      for (LauncherIconShape shape : LauncherIconShape.values()) {
        if (shape == LauncherIconShape.SYSTEM) continue;
        View tile = decor.findViewWithTag(shape);
        tile.performClick();
        ShadowLooper.idleMainLooper(650, java.util.concurrent.TimeUnit.MILLISECONDS);
        Bitmap image = drawShape(tile);
        int x = image.getWidth() / 2, y = image.getHeight() / 2;
        // The four-petal top and ghost bottom both curve inward along this axis.
        for (int direction : new int[]{-1, 1}) {
          int end = 0;
          while (end < y && Color.alpha(image.getPixel(x, y + direction * end)) >= 128) end++;
          int start = end;
          while (start < y && Color.alpha(image.getPixel(x, y + direction * start)) < 128) start++;
          assertTrue(shape.name(), start < y);
          assertEquals(shape.name(), 4 * tile.getResources().getDisplayMetrics().density, start - end, 1f);
        }
      }
    }
  }

  private static int ringAlpha(View tile) {
    Bitmap image = drawShape(tile);
    return Color.alpha(image.getPixel(tile.getWidth() / 2, Math.round(tile.getHeight() * 5.5f / 56f)));
  }

  private static void advanceFrames(int count) {
    for (int i = 0; i < count; i++) {
      ShadowLooper.idleMainLooper(10, java.util.concurrent.TimeUnit.MILLISECONDS);
    }
  }

  @Test public void shapePickerCrossfadesAndReboundsEvenWhenSelectionIsReversed() {
    // Robolectric replaces the Choreographer between tests. AndroidX caches the old one.
    ThreadLocal<?> handlers = ReflectionHelpers.getStaticField(
        androidx.dynamicanimation.animation.AnimationHandler.class, "sAnimatorHandler");
    handlers.remove();
    boolean wasPaused = ShadowChoreographer.isPaused();
    java.time.Duration frameDelay = ShadowChoreographer.getFrameDelay();
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      LauncherIconShape.CIRCLE.save(screen.get());
      openPage(screen.get().getWindow().getDecorView(), SettingsPage.LAUNCHER);
      screen.get().getWindow().getDecorView().findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE).performClick();
      ShadowLooper.idleMainLooper();
      View decor = ShadowDialog.getLatestDialog().getWindow().getDecorView();
      View from = decor.findViewWithTag(LauncherIconShape.CIRCLE);
      View to = decor.findViewWithTag(LauncherIconShape.ROUNDED_SQUARE);
      assertEquals(255, ringAlpha(from));
      assertEquals(0, ringAlpha(to));
      // Step through vsyncs explicitly so idle() doesn't consume the entire spring.
      ShadowChoreographer.setPaused(true);
      ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(10));
      to.performClick();
      advanceFrames(5);
      assertTrue("scale=" + to.getScaleX() + " alpha=" + ringAlpha(to), to.getScaleX() > 1f);
      assertEquals(to.getScaleX(), to.getScaleY(), 0f);
      advanceFrames(7);
      int oldAlpha = ringAlpha(from), newAlpha = ringAlpha(to);
      assertTrue(oldAlpha > 0 && oldAlpha < 255);
      assertEquals(255, oldAlpha + newAlpha, 2);
      from.performClick();
      assertEquals(oldAlpha, ringAlpha(from));
      advanceFrames(80);
      assertEquals(255, ringAlpha(from));
      assertEquals(0, ringAlpha(to));
      assertEquals(1f, from.getScaleX(), 0f);
      assertEquals(1f, to.getScaleY(), 0f);
    } finally {
      handlers.remove();
      ShadowChoreographer.setFrameDelay(frameDelay);
      ShadowChoreographer.setPaused(wasPaused);
    }
  }

  private void checkShapePicker(String name, LauncherIconShape selection) throws Exception {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      View root = screen.get().getWindow().getDecorView();
      openPage(root, SettingsPage.LAUNCHER);
      root.findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE).performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog dialog = (AlertDialog)ShadowDialog.getLatestDialog();
      View decor = dialog.getWindow().getDecorView();
      captureLayout(decor, name + "-default.png");
      View first = decor.findViewWithTag(LauncherIconShape.CIRCLE);
      int width = first.getWidth();
      decor.findViewWithTag(selection).performClick();
      ShadowLooper.idleMainLooper(600, java.util.concurrent.TimeUnit.MILLISECONDS);
      captureLayout(decor, name + "-selected.png");
      assertEquals(width, first.getWidth());
      assertNotNull(findText(decor, "形状"));
      assertNotNull(findText(decor, "保存"));
      assertDialogActions(dialog, true);
      assertLabelsFit(decor);
      int minTouch = Math.round(48 * decor.getResources().getDisplayMetrics().density);
      int index = 0;
      for (LauncherIconShape shape : LauncherIconShape.values()) {
        if (shape == LauncherIconShape.SYSTEM) continue;
        View tile = decor.findViewWithTag(shape);
        assertTrue(tile.getWidth() >= minTouch && tile.getHeight() >= minTouch);
        assertEquals(first.getTop() + (index / 4) * first.getHeight(), tile.getTop());
        assertEquals(first.getLeft() + (index % 4) * first.getWidth(), tile.getLeft(), 3);
        index++;
      }
    }
  }

  private static void assertDialogActions(AlertDialog dialog, boolean secondary) {
    MaterialButton primary = (MaterialButton)dialog.getButton(DialogInterface.BUTTON_POSITIVE);
    assertEquals(View.VISIBLE, primary.getVisibility());
    assertEquals(MaterialColors.getColor(primary, androidx.appcompat.R.attr.colorPrimary),
        primary.getBackgroundTintList().getColorForState(primary.getDrawableState(), 0));
    MaterialButton cancel = (MaterialButton)dialog.getButton(DialogInterface.BUTTON_NEGATIVE);
    assertEquals(secondary ? View.VISIBLE : View.GONE, cancel.getVisibility());
    if (secondary) assertTrue(cancel.getStrokeWidth() > 0);
  }

  @Test @Config(qualifiers = "zh-rTW-w360dp-h720dp-night-xhdpi")
  public void supportDialogsShowWeChatAndKoFiInDarkMode() throws Exception {
    checkSupportDialogs("dark");
  }

  @Test @Config(qualifiers = "ja-rJP-w800dp-h360dp-land-xhdpi")
  public void supportDialogsKeepImageAndActionsVisibleInLandscape() throws Exception {
    checkSupportDialogs("land");
  }

  private void checkSupportDialogs(String name) throws Exception {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity app = screen.get();
      View root = app.getWindow().getDecorView();
      openPage(root, SettingsPage.ABOUT);
      findText(root, app.getString(R.string.support_title)).performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
      assertEquals(app.getString(R.string.support_message),
          ((TextView) chooser.findViewById(R.id.support_message)).getText().toString());
      assertDialogActions(chooser, false);
      assertEquals(app.getString(R.string.close),
          chooser.getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
      MaterialButton wechat = chooser.findViewById(R.id.support_wechat);
      MaterialButton kofi = chooser.findViewById(R.id.support_kofi);
      assertEquals(app.getString(R.string.support_wechat), wechat.getText().toString());
      assertEquals("Ko-fi", kofi.getText().toString());
      assertEquals(wechat.getWidth(), kofi.getWidth(), 1);
      assertEquals(wechat.getTop(), kofi.getTop());
      assertEquals(wechat.getBottom(), kofi.getBottom());
      for (MaterialButton button : new MaterialButton[]{wechat, kofi}) {
        assertTrue(button.getStrokeWidth() > 0);
        assertNotNull(button.getIcon());
        assertEquals(MaterialButton.ICON_GRAVITY_TEXT_END, button.getIconGravity());
        assertLabelsFit(button);
      }
      captureLayout(chooser.getWindow().getDecorView(), "support-" + name + ".png");
      wechat.performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(chooser.isShowing());
      AlertDialog preview = (AlertDialog) ShadowDialog.getLatestDialog();
      ImageView image = preview.findViewById(R.id.support_image);
      assertEquals(app.getString(R.string.support_wechat), image.getContentDescription());
      assertTrue(image.getHeight() > image.getPaddingTop());
      assertEquals(ImageView.ScaleType.FIT_CENTER, image.getScaleType());
      var bitmap = ((android.graphics.drawable.BitmapDrawable)image.getDrawable()).getBitmap();
      assertEquals(1313, bitmap.getWidth());
      assertEquals(1313, bitmap.getHeight());
      assertDialogActions(preview, true);
      var save = preview.getButton(DialogInterface.BUTTON_POSITIVE);
      assertEquals(app.getString(R.string.support_save), save.getText().toString());
      assertLabelsFit(save);
      captureLayout(preview.getWindow().getDecorView(), "support-" + name + "-wechat.png");
      preview.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(preview.isShowing());
      findText(root, app.getString(R.string.support_title)).performClick();
      ShadowLooper.idleMainLooper();
      chooser = (AlertDialog) ShadowDialog.getLatestDialog();
      chooser.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(chooser.isShowing());
      assertNull(app.getSupportFragmentManager().findFragmentByTag(SupportDialog.IMAGE_TAG));
    }
  }

  @Test @Config(qualifiers = "ja-rJP-w360dp-h800dp-xhdpi")
  public void compactDialogsFitBackupAndLongLicenseActions() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.selectCombinedQs();
      try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
        MainActivity app = screen.get();
        ShadowLooper.idleMainLooper();
        View root = app.getWindow().getDecorView();
        openPage(root, SettingsPage.ABOUT);
        for (int label : new int[]{R.string.settings_backup, R.string.license_title}) {
          findText(root, app.getString(label)).performClick();
          ShadowLooper.idleMainLooper();
          AlertDialog dialog = (AlertDialog)ShadowDialog.getLatestDialog();
          View panel = dialog.getWindow().getDecorView();
          captureLayout(panel, label == R.string.settings_backup ? "backup-ja.png" : "license-ja.png");
          assertDialogActions(dialog, true);
          assertLabelsFit(dialog.getButton(DialogInterface.BUTTON_POSITIVE));
          assertLabelsFit(dialog.getButton(DialogInterface.BUTTON_NEGATIVE));
          if (label == R.string.settings_backup)
            assertLabelsFit(dialog.getButton(DialogInterface.BUTTON_NEUTRAL));
          dialog.dismiss();
          ShadowLooper.idleMainLooper();
        }
      }
    }
  }

  @Test
  public void optionalRestartsFollowTheWholeGroupAndStaySeparateFromSetup() throws Exception {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      View root = screen.get().getWindow().getDecorView();
      for (String tag : new String[]{"permission", "bluetooth", "appInfo", "share", "screenshot", "launcher"}) {
        MaterialCardView card = itemFor(root.findViewWithTag(tag + "_scope_retry"));
        ViewGroup list = (ViewGroup)card.getParent();
        ViewGroup page = (ViewGroup)list.getParent();
        TextView button = root.findViewWithTag(tag + "_restart");
        assertSame(tag, page, button.getParent());
        assertTrue(tag, page.indexOfChild(button) > page.indexOfChild(list));
        assertEquals(tag, View.GONE, button.getVisibility());
        assertEquals(screen.get().getString(switch (tag) {
          case "permission" -> R.string.restart_permission;
          case "bluetooth" -> R.string.restart_bluetooth;
          case "share" -> R.string.restart_share;
          case "appInfo" -> R.string.restart_settings;
          case "screenshot" -> R.string.restart_screenshot;
          default -> R.string.restart_launcher;
        }), button.getText());
      }
    }
  }

  @Test
  public void settingsRestartsMergeAndClearTogetherButLeaveSharePending() throws Exception {
    PanelApplication app = (PanelApplication)org.robolectric.RuntimeEnvironment.getApplication();
    class Service implements OptionalSettingsScope.Backend {
      List<String> packages = List.of();
      public List<String> scope() { return packages; }
      public void request(List<String> hosts, OptionalSettingsScope.Result result) {
        fail("Refreshing scope must not request a grant");
      }
    }
    Service service = new Service();
    CombinedQsSettings.setEnabled(app, AppInfoOpenSettingsProvider.KEY, true);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.BLUETOOTH_DETAILS, true);
    CombinedQsSettings.setEnabled(app, CombinedQsSettings.SHARE_SHEET, true);
    var jobs = new ArrayList<OptionalSettingsScope.RestartResult>();
    var bluetooth = new BluetoothDetailsScope(app, (allowed, result) -> jobs.add(result));
    ReflectionHelpers.setField(app, "bluetoothDetailsScope", bluetooth);
    bluetooth.bind(service);
    app.appInfoScope().bind(service);
    app.shareScope().bind(service);
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      View root = screen.get().getWindow().getDecorView();
      openPage(root, SettingsPage.SYSTEM);
      View single = root.findViewWithTag("appInfo_restart");
      View both = root.findViewWithTag("bluetooth_restart");
      View share = root.findViewWithTag("share_restart");
      assertFalse(single.isShown() || both.isShown() || share.isShown());
      service.packages = List.of(BluetoothDetailsSettings.SETTINGS_PACKAGE,
          BluetoothDetailsSettings.WIRELESS_PACKAGE, ShareSheetHook.PACKAGE);
      app.appInfoScope().refresh();
      assertTrue(single.isShown());
      bluetooth.refresh();
      app.shareScope().refresh();
      assertFalse(single.isShown());
      assertTrue(both.isShown() && share.isShown());
      capture(root, "system-restarts.png");
      both.performClick();
      assertEquals(1, jobs.size());
      assertFalse(single.isShown() || both.isShown());
      jobs.get(0).completed(RootRestart.Result.REQUESTED);
      settlePage();
      assertFalse(single.isShown() || both.isShown());
      assertTrue(share.isShown());
      assertFalse(app.appInfoScope().needsRestart());
      assertFalse(bluetooth.needsRestart());
    }
  }

  @Test
  public void homeLight() throws Exception {
    render(false);
  }

  @Test
  public void homeDark() throws Exception {
    render(true);
  }

  @Test
  @Config(qualifiers = "en-rUS-w360dp-h800dp-xhdpi")
  public void englishHomeAndDiagnostics() throws Exception {
    checkLanguage("Shirasagi · OPlus AOSP Panels", "AOSP keyboard picker", "Diagnostics", "Restart scopes", "en");
  }

  @Test @Config(qualifiers = "en-rGB-w360dp-h800dp-xhdpi")
  public void britishEnglishSettingsFitOnANarrowScreen() {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity app = screen.get();
      View root = app.getWindow().getDecorView();
      assertEquals("Open-source licence", app.getString(R.string.license_title));
      assertEquals("Move screenshot to the bin", app.getString(R.string.screenshot_trash));
      assertNotNull(findText(root, "Icon shapes and colour updates"));
      openPage(root, SettingsPage.QUICK);
      root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY));
      root.layout(0, 0, 720, 1600);
      assertLabelsFit(findText(root, "Torch brightness"));
      assertLabelsFit(findText(root, app.getString(R.string.channels_long_press)));
    }
  }

  @Test
  @Config(qualifiers = "ja-rJP-w360dp-h800dp-xhdpi")
  public void japaneseHomeAndDiagnostics() throws Exception {
    checkLanguage("しらさぎ・OPlus AOSP パネル", "AOSP 入力方法の選択", "診断ログ", "スコープを再起動", "ja");
  }

  @Test
  @Config(qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
  public void simplifiedChineseHomeAndDiagnostics() throws Exception {
    checkLanguage("Shirasagi・欧加原生面板", "原生输入法菜单", "诊断日志", "重启作用域", "zh-CN");
  }

  @Test
  @Config(qualifiers = "zh-rCN-w411dp-h891dp-night-xhdpi")
  public void simplifiedChineseQuickSettingsUseNativeLabels() throws Exception {
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      View decor = screen.get().getWindow().getDecorView();
      openPage(decor, SettingsPage.QUICK);
      assertNotNull(findText(decor, "原生快速设置"));
      assertNotNull(findText(decor, "原生电池图标"));
      assertNotNull(findText(decor, "长按通知显示原生通知控制"));
      capture(decor, "quick-zh-CN.png");
    }
  }

  @Test
  public void traditionalChineseHomeAndDiagnostics() throws Exception {
    checkLanguage("Shirasagi・歐加 AOSP 面板", "AOSP 輸入法選單", "診斷記錄", "重啟作用域", "zh-TW");
  }

  @Test
  public void diagnosticsShowsFeatureStatusAndAboutKeepsTheBackupPicker() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.selectCombinedQs();
      host.preferences.edit().putBoolean("privacy", true).commit();
      try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
        MainActivity app = controller.get();
        ShadowLooper.idleMainLooper();
        View root = app.getWindow().getDecorView();
        assertNull(findText(root, app.getString(R.string.feature_status)));
        root.findViewWithTag("diagnostics").performClick();
        ShadowLooper.idleMainLooper();
        findText(root, app.getString(R.string.feature_status)).performClick();
        AlertDialog status = (AlertDialog)ShadowDialog.getLatestDialog();
        View list = status.getWindow().getDecorView();
        assertNotNull(findText(list, app.getString(R.string.notification_footer)));
        assertNotNull(findText(list, app.getString(R.string.state_active)));
        assertNotNull(findText(list, app.getString(R.string.state_restart)));
        status.dismiss();
        app.getOnBackPressedDispatcher().onBackPressed();
        settlePage();
        openPage(root, SettingsPage.ABOUT);
        findText(root, app.getString(R.string.settings_backup)).performClick();
        AlertDialog backup = (AlertDialog)ShadowDialog.getLatestDialog();
        backup.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        var picker = org.robolectric.Shadows.shadowOf(app).getNextStartedActivityForResult().intent;
        assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT, picker.getAction());
        assertEquals("application/json", picker.getType());
      }
    }
  }

  @Test
  public void privacyPreviewAndReplacementAreIndependent() throws Exception {
    checkPreviewAndSwitch("privacy", R.string.privacy);
  }

  @Test
  public void userSwitcherCanBePreviewedBeforeEnablingOosReplacement() throws Exception {
    checkPreviewAndSwitch("users", R.string.users);
  }

  private void checkPreviewAndSwitch(String key, int label) throws Exception {
    try (TestSystemUiReceiver host = new TestSystemUiReceiver();
        ActivityController<MainActivity> controller =
        Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      ShadowLooper.idleMainLooper();
      View decor = activity.getWindow().getDecorView();
      openPage(decor, SettingsPage.QUICK);
      View preview = decor.findViewWithTag("preview_" + key);
      assertNotNull(findText(preview, activity.getString(label)));
      MaterialSwitch toggle = decor.findViewWithTag(key);
      assertSame(itemFor(toggle), itemFor(preview));
      assertEquals(activity.getString(R.string.replace_accessible, activity.getString(label)),
          toggle.getContentDescription());
      assertFalse(toggle.isChecked());
      preview.performClick();
      assertFalse(toggle.isChecked());
      toggle.performClick();
      java.util.List<String> commands = new java.util.ArrayList<>();
      for (android.content.Intent intent : org.robolectric.Shadows.shadowOf(
          activity.getApplication()).getBroadcastIntents()) {
        if (key.equals(intent.getStringExtra("feature"))) {
          assertEquals(Protocol.TARGET, intent.getPackage());
          commands.add(intent.getStringExtra("command"));
          if ("set".equals(intent.getStringExtra("command")))
            assertTrue(intent.getBooleanExtra("enabled", false));
        }
      }
      assertEquals(java.util.Arrays.asList("test", "set"), commands);
    }
  }

  @Test public void clockSecondsAndHiddenEstimateAreIndependentLiveHeaderOptions() throws Exception {
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.selectCombinedQs();
      try (ActivityController<MainActivity> controller =
          Robolectric.buildActivity(MainActivity.class).setup().visible()) {
        ShadowLooper.idleMainLooper();
        View decor = controller.get().getWindow().getDecorView();
        openPage(decor, SettingsPage.QUICK);
        MaterialSwitch seconds = decor.findViewWithTag(Protocol.QS_CLOCK_SECONDS);
        assertNull(decor.findViewWithTag("qs_battery_estimate"));
        MaterialSwitch hidden = decor.findViewWithTag(Protocol.QS_HIDE_ESTIMATE);
        assertFalse(hidden.isShown());
        assertFalse(hidden.isChecked());
        assertFalse(seconds.isShown());
        assertFalse(seconds.isChecked());
        assertFalse(seconds.isEnabled());
        decor.findViewWithTag("combined_qs").performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(seconds.isShown());
        assertFalse(decor.findViewWithTag("internet").isShown());
        assertTrue(seconds.isEnabled());
        assertNull(decor.findViewWithTag("qs_battery_estimate"));
        seconds.performClick();
        assertFalse(seconds.isChecked());
        assertFalse(seconds.isEnabled());
        ShadowLooper.idleMainLooper();
        assertTrue(seconds.isChecked());
        assertTrue(host.preferences.getBoolean(Protocol.QS_CLOCK_SECONDS, false));
        assertTrue(hidden.isShown());
        assertTrue(hidden.isEnabled());
        assertFalse(hidden.isChecked());
        hidden.performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(host.preferences.getBoolean(Protocol.QS_HIDE_ESTIMATE, false));
        controller.recreate();
        ShadowLooper.idleMainLooper();
        decor = controller.get().getWindow().getDecorView();
        seconds = decor.findViewWithTag(Protocol.QS_CLOCK_SECONDS);
        hidden = decor.findViewWithTag(Protocol.QS_HIDE_ESTIMATE);
        assertTrue(hidden.isChecked());
        assertTrue(hidden.isEnabled());
        assertNull(decor.findViewWithTag("qs_battery_estimate"));
        assertTrue(seconds.isShown());
        assertTrue(seconds.isChecked());
        assertTrue(seconds.isEnabled());
        decor.findViewWithTag("combined_qs").performClick();
        assertFalse(seconds.isEnabled());
        assertTrue(seconds.isChecked());
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertFalse(seconds.isShown());
        assertTrue(decor.findViewWithTag("internet").isShown());
      }
    }
  }

  @Test public void clipboardAndKeyguardOptionsAreIndependentOfQuickSettings() throws Exception {
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.runtime.clipboard.ready = true;
      host.runtime.clipboardToasts.ready = true;
      host.runtime.overflow.ready = true;
      host.runtime.capsuleColors.ready = true;
      host.runtime.capsuleText.ready = true;
      try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
        ShadowLooper.idleMainLooper();
        View root = controller.get().getWindow().getDecorView();
        assertFalse(((MaterialSwitch) root.findViewWithTag("combined_qs")).isChecked());
        for (String key : new String[]{Protocol.CLIPBOARD_TOAST, Protocol.CLIPBOARD,
            Protocol.LOCK_CAPSULE_TEXT, Protocol.LOCK_CAPSULE_COLORS, Protocol.LOCK_OVERFLOW}) {
          MaterialSwitch toggle = root.findViewWithTag(key);
          assertTrue(toggle.isEnabled());
          assertFalse(toggle.isChecked());
          toggle.performClick();
          ShadowLooper.idleMainLooper();
          assertTrue(toggle.isChecked());
          assertTrue(host.preferences.getBoolean(key, false));
          if (key.equals(Protocol.CLIPBOARD_TOAST)) assertFalse(host.preferences.getBoolean(Protocol.CLIPBOARD, false));
          if (key.equals(Protocol.LOCK_CAPSULE_TEXT)) assertFalse(host.preferences.getBoolean(Protocol.LOCK_CAPSULE_COLORS, false));
          if (key.equals(Protocol.LOCK_CAPSULE_COLORS)) assertFalse(host.preferences.getBoolean(Protocol.LOCK_OVERFLOW, false));
        }
        assertNull(root.findViewWithTag("notification_cards"));
      }
    }
  }

  @Test public void mediaOutputMyfcIsOptInAndOnlyShownWithTheReplacement() throws Exception {
    try (var host = new TestSystemUiReceiver();
         var controller = Robolectric.buildActivity(MainActivity.class)) {
      host.runtime.mediaHook = true;
      controller.setup().visible();
      ShadowLooper.idleMainLooper();
      View root = controller.get().getWindow().getDecorView();
      openPage(root, SettingsPage.QUICK);
      MaterialSwitch media = root.findViewWithTag("media");
      MaterialSwitch myfc = root.findViewWithTag(Protocol.MEDIA_OUTPUT_MYFC);
      assertSame(itemFor(media), itemFor(myfc));
      assertFalse(myfc.isShown());
      assertFalse(myfc.isEnabled());
      media.performClick();
      settlePage();
      assertTrue(myfc.isShown() && myfc.isEnabled());
      assertFalse(myfc.isChecked());
      assertNull(settingIcon(myfc).getBackground());
      myfc.performClick();
      ShadowLooper.idleMainLooper();
      assertTrue(host.runtime.enabled(Protocol.MEDIA_OUTPUT_MYFC));
      media.performClick();
      settlePage();
      assertFalse(myfc.isShown());
      assertFalse(host.runtime.enabled(Protocol.MEDIA_OUTPUT_MYFC));
      media.performClick();
      settlePage();
      assertTrue(myfc.isShown() && myfc.isChecked());
      assertTrue(host.runtime.enabled(Protocol.MEDIA_OUTPUT_MYFC));
    }
  }

  @Test public void separateModeKeepsMediaOptionsAccessibleWithAospCombinedPreference() throws Exception {
    try (var host = new TestSystemUiReceiver();
         var controller = Robolectric.buildActivity(MainActivity.class)) {
      host.runtime.combinedQs.status = R.string.combined_separate;
      host.runtime.mediaHook = true;
      host.preferences.edit().putBoolean("media", true).apply();
      assertTrue(CombinedQsSettings.setEnabled(controller.get(), CombinedQsSettings.QUERY, true));
      controller.setup().visible();
      ShadowLooper.idleMainLooper();
      View root = controller.get().getWindow().getDecorView();
      openPage(root, SettingsPage.QUICK);
      MaterialSwitch myfc = root.findViewWithTag(Protocol.MEDIA_OUTPUT_MYFC);
      assertTrue(myfc.isShown() && myfc.isEnabled());
      assertFalse(myfc.isChecked());
      myfc.performClick();
      ShadowLooper.idleMainLooper();
      assertTrue(host.runtime.enabled(Protocol.MEDIA_OUTPUT_MYFC));
    }
  }

  @Test public void oplusFeedbackFollowsEitherTargetAndRetainsItsValueWhileHidden() throws Exception {
    try (var host = new TestSystemUiReceiver();
         var controller = Robolectric.buildActivity(MainActivity.class)) {
      host.runtime.channelsHook = true;
      controller.setup().visible();
      ShadowLooper.idleMainLooper();
      View root = controller.get().getWindow().getDecorView();
      openPage(root, SettingsPage.QUICK);
      MaterialSwitch qs = root.findViewWithTag("combined_qs");
      MaterialSwitch channels = root.findViewWithTag("channels");
      MaterialSwitch toggle = root.findViewWithTag(Protocol.OPLUS_HAPTICS);
      MaterialCardView card = itemFor(channels);
      var bottom = card.getShapeAppearanceModel().getBottomLeftCornerSize();
      var bounds = new android.graphics.RectF(0, 0, card.getWidth(), card.getHeight());
      float density = root.getResources().getDisplayMetrics().density;
      assertEquals(28 * density, bottom.getCornerSize(bounds), .5f);
      assertRippleClipped((View)channels.getParent(), "last row");
      assertEquals(View.GONE, itemFor(toggle).getVisibility());
      assertFalse(toggle.isEnabled());

      channels.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(toggle.isShown() && toggle.isEnabled());
      assertFalse(toggle.isChecked());
      assertEquals(4 * density, card.getShapeAppearanceModel().getBottomLeftCornerSize().getCornerSize(bounds), .5f);
      assertRippleClipped((View)channels.getParent(), "middle row");
      View icon = settingIcon(toggle);
      View peer = settingIcon(channels);
      assertNull(icon.getBackground());
      assertNotNull(peer.getBackground());
      assertEquals(peer.getWidth(), icon.getWidth());
      assertEquals(peer.getPaddingStart(), icon.getPaddingStart());
      toggle.performClick();
      ShadowLooper.idleMainLooper();
      assertTrue(host.runtime.enabled(Protocol.OPLUS_HAPTICS));

      qs.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(toggle.isShown() && toggle.isChecked());
      channels.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(toggle.isShown() && toggle.isEnabled());
      qs.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertEquals(View.GONE, itemFor(toggle).getVisibility());
      assertFalse(toggle.isEnabled());
      assertEquals(bottom, card.getShapeAppearanceModel().getBottomLeftCornerSize());
      assertRippleClipped((View)channels.getParent(), "last row again");
      assertTrue(host.runtime.enabled(Protocol.OPLUS_HAPTICS));

      qs.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(toggle.isShown() && toggle.isChecked());
      toggle.performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(host.runtime.enabled(Protocol.OPLUS_HAPTICS));
    }
  }

  private View settingIcon(MaterialSwitch toggle) {
    ViewGroup row = (ViewGroup)toggle.getParent();
    return ((ViewGroup)row.getChildAt(0)).getChildAt(0);
  }

  @Test public void screenshotListOptionsSurviveRecreationWithoutSystemUi() throws Exception {
    try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      ShadowLooper.idleMainLooper();
      View root = controller.get().getWindow().getDecorView();
      openPage(root, SettingsPage.PREVIEWS);
      MaterialSwitch showMindSpace = root.findViewWithTag(CombinedQsSettings.HIDE_MIND_SPACE);
      MaterialSwitch trash = root.findViewWithTag(CombinedQsSettings.SHOW_DELETE);
      assertFalse(showMindSpace.isShown());
      assertFalse(trash.isShown());
      assertFalse(showMindSpace.isEnabled());
      assertFalse(trash.isEnabled());
      assertFalse(showMindSpace.isChecked());
      assertFalse(trash.isChecked());
      root.findViewWithTag(CombinedQsSettings.SCREENSHOT).performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(showMindSpace.isShown());
      assertTrue(trash.isShown());
      assertTrue(showMindSpace.isEnabled());
      assertTrue(trash.isEnabled());
      showMindSpace.performClick();
      assertFalse(trash.isChecked());
      controller.recreate();
      ShadowLooper.idleMainLooper();
      root = controller.get().getWindow().getDecorView();
      showMindSpace = root.findViewWithTag(CombinedQsSettings.HIDE_MIND_SPACE);
      trash = root.findViewWithTag(CombinedQsSettings.SHOW_DELETE);
      assertTrue(showMindSpace.isChecked());
      assertFalse(trash.isChecked());
      trash.performClick();
      assertTrue(CombinedQsSettings.enabled(controller.get(), CombinedQsSettings.SHOW_DELETE));
      assertFalse(CombinedQsSettings.enabled(controller.get(), CombinedQsSettings.HIDE_MIND_SPACE));
      View parent = root.findViewWithTag(CombinedQsSettings.SCREENSHOT);
      parent.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertFalse(showMindSpace.isShown());
      assertFalse(trash.isShown());
      assertTrue(root.findViewWithTag(Protocol.CLIPBOARD_TOAST).isShown());
      parent.performClick();
      ShadowLooper.idleMainLooper(60, java.util.concurrent.TimeUnit.MILLISECONDS);
      parent.performClick();
      parent.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(showMindSpace.isShown() && showMindSpace.isChecked());
      assertTrue(trash.isShown() && trash.isChecked());
      trash.requestRectangleOnScreen(new android.graphics.Rect(0, 0, trash.getWidth(), trash.getHeight()), true);
      capture(root, "screenshot-settings.png");
      showMindSpace.performClick();
      assertFalse(showMindSpace.isChecked());
      assertTrue(CombinedQsSettings.enabled(controller.get(), CombinedQsSettings.HIDE_MIND_SPACE));
    }
  }

  @Test
  public void combinedQsCanBeEnabledAndRevertedWhileSystemUiIsOffline() {
    try (ActivityController<MainActivity> controller =
        Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      ShadowLooper.idleMainLooper();
      View decor = activity.getWindow().getDecorView();
      openPage(decor, SettingsPage.QUICK);
      MaterialSwitch toggle = decor.findViewWithTag("combined_qs");
      assertNotNull(toggle);
      assertFalse(toggle.isChecked());
      assertFalse(readCombinedSetting(activity));
      toggle.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(readCombinedSetting(activity));
      for (String feature : Protocol.KEYS)
        assertEquals(feature, Protocol.qsOption(feature) || Protocol.OPLUS_HAPTICS.equals(feature) || "channels".equals(feature),
            decor.findViewWithTag(feature).isShown());
      controller.recreate();
      ShadowLooper.idleMainLooper();
      toggle = controller.get().getWindow().getDecorView().findViewWithTag("combined_qs");
      assertTrue(toggle.isChecked());
      toggle.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertFalse(readCombinedSetting(controller.get()));
      decor = controller.get().getWindow().getDecorView();
      for (String feature : Protocol.KEYS)
        assertEquals(feature, Protocol.oosPanel(feature) || "channels".equals(feature), decor.findViewWithTag(feature).isShown());
      assertNull(controller.get().getContentResolver().call(CombinedQsSettings.URI, "set", null, null));
    }
  }

  @Test public void optionsCanReopenBeforeTheCollapseFinishes() {
    try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      View decor = activity.getWindow().getDecorView();
      openPage(decor, SettingsPage.QUICK);
      MaterialSwitch toggle = decor.findViewWithTag("combined_qs");
      View inputMethod = decor.findViewWithTag("ime");
      View net = decor.findViewWithTag("internet");
      toggle.performClick();
      ShadowLooper.idleMainLooper(80, java.util.concurrent.TimeUnit.MILLISECONDS);
      toggle.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(net.isShown());
      assertFalse(decor.findViewWithTag(Protocol.QS_CLOCK_SECONDS).isShown());
      assertTrue(findText(decor, activity.getString(R.string.section_oos)).isShown());
      assertTrue(findText(decor, activity.getString(R.string.try_hint)).isShown());
      assertFalse(inputMethod.isShown());
      activity.getOnBackPressedDispatcher().onBackPressed();
      settlePage();
      openPage(decor, SettingsPage.SYSTEM);
      assertTrue(inputMethod.isShown());
      assertFalse(readCombinedSetting(activity));
      assertStatus(decor, R.string.offline);
    }
  }

  private static void assertStatus(View decor, int message) {
    TextView status = decor.findViewWithTag("system_ui_status");
    assertEquals(status.getResources().getString(message), status.getText().toString());
    MaterialCardView card = decor.findViewWithTag("system_ui_status_card");
    boolean required = message == R.string.restart_required;
    int background = MaterialColors.getColor(card, required ? androidx.appcompat.R.attr.colorPrimary
        : com.google.android.material.R.attr.colorSecondaryContainer);
    int foreground = MaterialColors.getColor(card, required ? com.google.android.material.R.attr.colorOnPrimary
        : com.google.android.material.R.attr.colorOnSecondaryContainer);
    assertEquals(background, card.getCardBackgroundColor().getDefaultColor());
    assertEquals(foreground, status.getCurrentTextColor());
    ViewGroup row = (ViewGroup)card.getChildAt(0);
    for (int i : new int[]{0, row.getChildCount() - 1})
      assertEquals(foreground, ((android.widget.ImageView)row.getChildAt(i)).getImageTintList().getDefaultColor());
    if (required) {
      assertNotEquals(MaterialColors.getColor(card, com.google.android.material.R.attr.colorSecondaryContainer),
          background);
      assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(foreground, background) >= 4.5);
    }
  }

  @Test @Config(qualifiers = "+night")
  public void darkRestartHighlightClearsWhenSettingIsReverted() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      ShadowLooper.idleMainLooper();
      View decor = ui.get().getWindow().getDecorView();
      View battery = decor.findViewWithTag(CombinedQsSettings.HOME_BATTERY);
      battery.performClick();
      assertStatus(decor, R.string.restart_required);
      capture(decor, "home-restart-dark.png");
      battery.performClick();
      assertStatus(decor, R.string.offline);
    }
  }

  @Test public void restartStatusTracksAppliedSettingsAcrossReopenAndRevert() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.runtime.combinedQs.status = R.string.combined_oos;
      Field battery = Reflect.field(HomeBatteryHook.class, "enabled");
      battery.set(host.runtime.homeBattery, false);
      try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
        ShadowLooper.idleMainLooper();
        MainActivity activity = controller.get();
        View decor = activity.getWindow().getDecorView();
        assertStatus(decor, R.string.connected);
        View quick = decor.findViewWithTag("combined_qs");
        ((View)quick.getParent()).performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertFalse(findText(decor, activity.getString(R.string.section_oos)).isShown());
        assertFalse(findText(decor, activity.getString(R.string.try_hint)).isShown());
        assertStatus(decor, R.string.restart_required);
        assertNull(decor.findViewWithTag("restart_to_apply"));
        decor.findViewWithTag("system_ui_status_card").performClick();
        AlertDialog dialog = (AlertDialog)ShadowDialog.getLatestDialog();
        assertNotNull(findText(dialog.getWindow().getDecorView(), activity.getString(R.string.restart_title)));
        View message = dialog.findViewById(android.R.id.message);
        assertTrue(message == null || !message.isShown());
        assertEquals(activity.getString(R.string.restart),
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(dialog.isShowing());
        assertStatus(decor, R.string.restart_required);
        capture(decor, "home-restart.png");
        decor.findViewWithTag(CombinedQsSettings.HOME_BATTERY).performClick();
        ShadowLooper.idleMainLooper();
        assertStatus(decor, R.string.restart_required);
        quick.performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertStatus(decor, R.string.restart_required);
      }
      try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
        ShadowLooper.idleMainLooper();
        View decor = controller.get().getWindow().getDecorView();
        assertStatus(decor, R.string.restart_required);
        battery.set(host.runtime.homeBattery, true);
        controller.pause().resume();
        ShadowLooper.idleMainLooper();
        assertStatus(decor, R.string.connected);
      }
    }
  }

  @Test public void credentialSwitchUpdatesTheRunningHostWithoutRestartingQs() throws Exception {
    try (var host = new TestSystemUiReceiver();
         var c = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      String key = CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER;
      ShadowLooper.idleMainLooper();
      for (boolean choice : new boolean[]{true, false, true}) {
        View decor = c.get().getWindow().getDecorView();
        MaterialSwitch sw = decor.findViewWithTag(key);
        assertNotEquals(choice, sw.isChecked());
        sw.performClick();
        ShadowLooper.idleMainLooper();
        assertStatus(decor, R.string.connected);
        assertEquals(choice, host.runtime.credentialBouncer.choice().booleanValue());
        assertEquals(choice, CombinedQsSettings.enabled(c.get(), key));
        assertFalse(readCombinedSetting(c.get()));
        c.recreate();
        ShadowLooper.idleMainLooper();
        assertStatus(c.get().getWindow().getDecorView(), R.string.connected);
      }
    }
  }

  @Test public void autoConfirmFollowsTheCredentialSwitchAndKeepsItsChoice() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      host.runtime.credentialBouncer.autoConfirm.ready = true;
      try (var c = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
        ShadowLooper.idleMainLooper();
        View root = c.get().getWindow().getDecorView();
        openPage(root, SettingsPage.LOCK);
        MaterialSwitch parent = root.findViewWithTag(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER);
        MaterialSwitch option = root.findViewWithTag(Protocol.PIN_AUTO_CONFIRM);
        assertNotSame(itemFor(parent), itemFor(option));
        assertNotNull(settingIcon(option).getBackground());
        assertFalse(option.isEnabled());
        assertFalse(option.isShown());
        parent.performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(option.isShown());
        assertEquals(settingIcon(parent).getWidth(), settingIcon(option).getWidth());
        assertTrue(option.isEnabled());
        assertFalse(option.isChecked());
        option.performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(host.runtime.enabled(Protocol.PIN_AUTO_CONFIRM));
        parent.performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertFalse(option.isShown());
        assertFalse(host.runtime.enabled(Protocol.PIN_AUTO_CONFIRM));
        assertTrue(host.preferences.getBoolean(Protocol.PIN_AUTO_CONFIRM, false));
        parent.performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(option.isChecked());
        assertTrue(host.runtime.enabled(Protocol.PIN_AUTO_CONFIRM));
        option.performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(host.runtime.enabled(Protocol.PIN_AUTO_CONFIRM));
      }
    }
  }

  @Test public void homeBatterySwitchWorksWithoutCombinedQs() {
    try (ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity app = c.get();
      String key = CombinedQsSettings.HOME_BATTERY;
      MaterialSwitch sw = app.getWindow().getDecorView().findViewWithTag(key);
      assertFalse(sw.isChecked());
      sw.performClick();
      assertStatus(app.getWindow().getDecorView(), R.string.restart_required);
      assertFalse(readCombinedSetting(app));
      assertTrue(app.getContentResolver().call(CombinedQsSettings.URI, key, null, null).getBoolean(key));
      c.recreate();
      MaterialSwitch restored = c.get().getWindow().getDecorView().findViewWithTag(key);
      assertTrue(restored.isChecked());
      assertStatus(c.get().getWindow().getDecorView(), R.string.restart_required);
      restored.performClick();
      assertStatus(c.get().getWindow().getDecorView(), R.string.offline);
      assertFalse(CombinedQsSettings.enabled(c.get(), key));
    }
  }

  @Test public void oldEnabledMobileOrderSettingIsIgnoredAfterUpgrade() {
    String key = "mobile_type_before_signal";
    var context = org.robolectric.RuntimeEnvironment.getApplication();
    assertTrue(CombinedQsSettings.setEnabled(context, key, true));
    try (ActivityController<MainActivity> c = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity app = c.get();
      assertNull(app.getWindow().getDecorView().findViewWithTag(key));
      assertNull(app.getContentResolver().call(CombinedQsSettings.URI, key, null, null));
    }
  }

  private boolean readCombinedSetting(MainActivity activity) {
    android.os.Bundle value = activity.getContentResolver().call(
        CombinedQsSettings.URI, CombinedQsSettings.QUERY, null, null);
    assertNotNull(value);
    return value.getBoolean(CombinedQsSettings.QUERY);
  }

  @Test
  public void unlockedShadeTracksItsPanelFraction() {
    assertFalse(CombinedQsExpansion.isOpen(0f, 0, false, true, true));
    assertTrue(CombinedQsExpansion.isOpen(.1f, 0, false, false, false));
    assertTrue(CombinedQsExpansion.isOpen(1f, 0, false, true, true));
    assertFalse(CombinedQsExpansion.isOpen(1f, 0, true, true, true));
  }

  @Test public void lockedPullShowsOnlyDuringAnAllowedVisibleGesture() {
    for (int state : new int[]{CombinedQsExpansion.KEYGUARD, CombinedQsExpansion.SHADE_LOCKED}) {
      for (float drag : new float[]{0f,.2f,1f,.3f,0f})
        assertEquals(drag > 0f, CombinedQsExpansion.isOpen(drag, state, false, true, true));
      assertFalse(CombinedQsExpansion.isOpen(1f, state, false, false, true));
      assertFalse(CombinedQsExpansion.isOpen(1f, state, false, true, false));
      assertFalse(CombinedQsExpansion.isOpen(1f, state, true, true, true));
      assertFalse(CombinedQsExpansion.isOpen(Float.NaN, state, false, true, true));
    }
    assertFalse(CombinedQsExpansion.isOpen(1f, 5, false, true, true));
  }

  private void checkLanguage(String fullName, String picker, String log, String confirm, String tag)
      throws Exception {
    try (ActivityController<MainActivity> controller =
        Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      ShadowLooper.idleMainLooper();
      View decor = activity.getWindow().getDecorView();
      String shortName = "ja".equals(tag) ? "しらさぎ" : "Shirasagi";
      TextView heading = decor.findViewWithTag("home_title");
      assertNotNull(heading);
      String version = GitHubUpdates.INSTALLED_LABEL;
      boolean ci = "ci".equals(BuildConfig.BUILD_TYPE);
      assertEquals(shortName, heading.getText().toString());
      TextView number = decor.findViewWithTag("home_version");
      assertEquals(version + (ci ? "\u00a0CI" : ""), number.getText().toString());
      var spans = (android.text.Spanned) number.getText();
      assertEquals(ci ? 1 : 0, spans.getSpans(0, spans.length(), CiBadge.class).length);
      String spokenVersion = activity.getString(R.string.installed_version, version);
      assertEquals(spokenVersion + (ci ? " CI" : ""), number.getContentDescription().toString());
      assertNull(findText(decor, spokenVersion));
      var pm = activity.getPackageManager();
      assertEquals(shortName, activity.getTitle().toString());
      assertEquals(fullName, activity.getApplicationInfo().loadLabel(pm).toString());
      assertEquals(shortName, pm.getActivityInfo(activity.getComponentName(), 0).loadLabel(pm).toString());
      int width = Math.round(320 * activity.getResources().getDisplayMetrics().density);
      decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(1782, View.MeasureSpec.EXACTLY));
      decor.layout(0, 0, width, 1782);
      assertTrue(heading.getHeight() >= heading.getLayout().getHeight());
      assertEquals(new MaterialTextView(activity).getLetterSpacing(), heading.getLetterSpacing(), 0f);
      assertTitleLayout(heading, number);
      captureLayout(decor, (ci ? "ci-" : "locale-") + tag + "-compact.png");
      View help = decor.findViewWithTag("help");
      assertEquals(activity.getString(R.string.help_title), help.getContentDescription());
      ViewGroup toolbar = (ViewGroup) help.getParent();
      assertSame(help, toolbar.getChildAt(toolbar.getChildCount() - 1));
      assertTrue(help.getRight() <= toolbar.getWidth());
      assertTrue(help.getWidth() >= 48 * activity.getResources().getDisplayMetrics().density);
      assertNotNull(findText(decor, picker));
      assertNotNull(findText(decor, activity.getString(R.string.privacy)));
      assertNotNull(findText(decor, activity.getString(R.string.try_hint)));
      assertHomeSwitches(decor);
      assertLabelsFit((View)heading.getParent());
      TextView sync = (TextView) findText(decor, activity.getString(R.string.clipboard_sync_toast));
      TextView capsule = (TextView) findText(decor, activity.getString(R.string.lock_capsule_colors));
      TextView summary = (TextView) findText(decor, activity.getString(R.string.combined_desc));
      for (TextView label : new TextView[] {summary, sync, capsule}) {
        assertEquals(Layout.BREAK_STRATEGY_SIMPLE, label.getBreakStrategy());
        assertEquals("ja".equals(tag) ? LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE
            : LineBreakConfig.LINE_BREAK_WORD_STYLE_NONE, label.getLineBreakWordStyle());
      }
      capture(decor, (ci ? "ci-" : "locale-") + tag + ".png");
      assertTitleLayout(heading, number);
      assertLabelsFit((View)heading.getParent());
      help.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog notes = (AlertDialog) ShadowDialog.getLatestDialog();
      View panel = notes.getWindow().getDecorView();
      assertNotNull(findText(panel, activity.getString(R.string.help_title)));
      assertNotNull(findText(panel, activity.getString(R.string.help_scope)));
      assertNotNull(findText(panel, activity.getString(R.string.help_companions)));
      assertTrue(activity.getString(R.string.help_companions).contains("ColorOS Notification Icon Enhancer"));
      for (String label : new String[]{"MYFC", "COE", "ColorOSNotifyIcon"}) {
        MaterialButton link = (MaterialButton)findText(panel, label);
        assertNotNull(link);
        assertNotNull(link.getIcon());
        assertTrue(link.getStrokeWidth() > 0);
        assertEquals(MaterialColors.getColor(link, com.google.android.material.R.attr.colorOutlineVariant),
            link.getStrokeColor().getDefaultColor());
        assertEquals(MaterialColors.getColor(link, androidx.appcompat.R.attr.colorPrimary),
            link.getCurrentTextColor());
      }
      panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(1782, View.MeasureSpec.AT_MOST));
      panel.layout(0, 0, width, panel.getMeasuredHeight());
      captureLayout(panel, "help-" + tag + ".png");
      assertLabelsFit(panel.findViewById(R.id.help_myfc));
      assertLabelsFit(panel.findViewById(R.id.help_coe));
      assertLabelsFit(panel.findViewById(R.id.help_coloros_notify_icon));
      assertDialogActions(notes, false);
      notes.dismiss();
      ShadowLooper.idleMainLooper();
      if ("ja".equals(tag)) {
        openPage(decor, SettingsPage.PREVIEWS);
        sync.requestRectangleOnScreen(new android.graphics.Rect(0, 0, sync.getWidth(), sync.getHeight()), true);
        capture(decor, "clipboard-settings-ja.png");
        activity.getOnBackPressedDispatcher().onBackPressed();
        settlePage();
      }
      View restart = decor.findViewWithTag("restart_ui");
      assertEquals(activity.getString(R.string.restart_scopes), restart.getContentDescription());
      restart.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
      assertTrue(dialog.isShowing());
      assertNotNull(findText(dialog.getWindow().getDecorView(), confirm));
      assertDialogActions(dialog, true);
      View panelView = dialog.getWindow().getDecorView();
      TextView message = (TextView)findText(panelView, activity.getString(R.string.restart_scopes_note));
      assertNotNull(message);
      assertLabelsFit(message);
      if ("ja".equals(tag)) {
        captureLayout(panelView, "restart-ja.png");
        TextView title = (TextView)findText(panelView, confirm);
        assertEquals(LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE, title.getLineBreakWordStyle());
        assertEquals(LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE, message.getLineBreakWordStyle());
      }
      dialog.dismiss();
      activity.getWindow().getDecorView().findViewWithTag("diagnostics").performClick();
      ShadowLooper.idleMainLooper();
      assertNotNull(findText(activity.getWindow().getDecorView(), log));
      assertNotNull(findText(activity.getWindow().getDecorView(), activity.getString(R.string.feature_status)));
      assertTrue(activity.getString(R.string.status_hooks, 1,2,3,4,5,6,7,8,9,10).contains("10"));
    }
  }

  @Test
  public void diagnosticHistoryRendersInTheLanguageOfTheReader() throws Exception {
    var app = org.robolectric.RuntimeEnvironment.getApplication();
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.runtime.modesHook = true;
      host.runtime.note(R.string.wifi_count, 7);
      RuntimeReply reply = host.runtime.handleCommand(new android.content.Intent()
          .putExtra("command", "set").putExtra("feature", "modes").putExtra("enabled", true));
      assertNull(reply.failure());
      assertEquals(1, reply.code());
      DiagnosticSnapshot.remember(app, reply.report());
    }
    String payload = DiagnosticSnapshot.read(app).text();
    String[][] cases = {
      {"ja", "サイレント モードの置き換え：有効"},
      {"en", "Do Not Disturb shortcut replacement: On"},
      {"zh-Hans", "勿扰模式入口替换：已启用"},
      {"zh-Hant", "勿擾模式入口替換：已啟用"}
    };
    for (String[] pair : cases) {
      android.content.res.Configuration config = new android.content.res.Configuration();
      config.setLocale(java.util.Locale.forLanguageTag(pair[0]));
      android.content.Context ctx = app.createConfigurationContext(config);
      assertFalse(payload.contains(pair[1]));
      String report = DiagnosticReport.render(ctx, payload);
      assertTrue(report, report.contains(pair[1]));
      assertTrue(report.contains(ctx.getString(R.string.status_header, ctx.getString(R.string.available))));
      assertTrue(report.contains(ctx.getString(R.string.wifi_count, 7)));
      assertTrue(report.contains(ctx.getString(R.string.home_battery)));
      assertTrue(report.contains(ctx.getString(R.string.channels) + ": hook="));
      assertTrue(report.contains(ctx.getString(R.string.ime_status, ctx.getString(R.string.unreadable))));
    }
  }

  private void render(boolean dark) throws Exception {
    AppCompatDelegate.setDefaultNightMode(
        dark ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    try (ActivityController<MainActivity> controller =
        Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      ShadowLooper.idleMainLooper();
      View decor = activity.getWindow().getDecorView();
      assertHomeSwitches(decor);
      assertNotNull(findText(decor, "使用者切換"));
      assertNotNull(findText(decor, "勿擾模式"));
      assertNotNull(findText(decor, "手電筒亮度"));
      assertNotNull(findText(decor, "隱私指示器"));
      assertNotNull(findText(decor, "AOSP 輸入法選單"));
      assertEquals("AOSP 輸入法選單 · 開啟選單", decor.findViewWithTag("preview_ime").getContentDescription());
      assertNotNull(findText(decor, "長按通知顯示 AOSP 通知控制"));
      assertNull(findText(decor, "長按通知即可調整提醒方式或對話設定"));
      assertNull(findText(decor, "OOS  /  ANDROID"));
      View restart = decor.findViewWithTag("restart_ui");
      assertEquals("重啟作用域", restart.getContentDescription());
      assertEquals(0, ((ViewGroup)restart.getParent()).indexOfChild(restart));
      capture(decor, dark ? "home-dark.png" : "home-light.png");
      assertCategoryIcons(decor, dark);
      Field scrollField = MainActivity.class.getDeclaredField("scroll");
      scrollField.setAccessible(true);
      ScrollView scroll = (ScrollView) scrollField.get(activity);
      assertEquals(MaterialColors.getColor(scroll, com.google.android.material.R.attr.colorSurfaceContainer),
          ((ColorDrawable) ((View)scroll.getParent()).getBackground()).getColor());
      int surface = MaterialColors.getColor(scroll, com.google.android.material.R.attr.colorSurfaceBright);
      for (String key : new String[]{"combined_qs", Protocol.LOCK_CAPSULE_COLORS}) {
        MaterialCardView card = itemFor(decor.findViewWithTag(key));
        assertEquals(key, surface, card.getCardBackgroundColor().getDefaultColor());
      }
      scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
      capture(decor, dark ? "home-bottom-dark.png" : "home-bottom-light.png");
      int indexY = scroll.getScrollY();
      for (SettingsPage page : SettingsPage.values()) {
        if (page.summary == 0) continue;
        assertFalse(decor.findViewWithTag("combined_qs").isShown());
        openPage(decor, page);
        assertFalse(decor.findViewWithTag("home_logo").isShown());
        ScrollView detail = (ScrollView)scrollField.get(activity);
        View category = (View)detail.getParent();
        View title = findText(category, activity.getString(page.title));
        assertNotNull(page.name(), title);
        assertTrue(page.name(), title.isShown());
        assertLabelsFit(category);
        captureLayout(decor, "settings-" + page.name() + (dark ? "-dark.png" : "-light.png"));
        activity.getOnBackPressedDispatcher().onBackPressed();
        settlePage();
        assertTrue(decor.findViewWithTag("home_logo").isShown());
        assertEquals(indexY, scroll.getScrollY());
      }
      restart.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
      assertTrue(confirmation.isShowing());
      confirmation.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(confirmation.isShowing());
      Method log = MainActivity.class.getDeclaredMethod("showDiagnostics");
      log.setAccessible(true);
      log.invoke(activity);
      settlePage();
      capture(
          activity.getWindow().getDecorView(),
          dark ? "diagnostics-dark.png" : "diagnostics-light.png");
    }
  }

  private void assertCategoryIcons(View root, boolean dark) {
    float density = root.getResources().getDisplayMetrics().density;
    var backgrounds = new java.util.HashSet<Integer>();
    for (SettingsPage page : SettingsPage.values()) {
      if (page.summary == 0) continue;
      MaterialCardView card = root.findViewWithTag(page);
      ViewGroup row = (ViewGroup)card.getChildAt(0);
      ImageView icon = (ImageView)row.getChildAt(0);
      assertEquals(Math.round(40 * density), icon.getWidth());
      assertEquals(icon.getWidth(), icon.getHeight());
      assertEquals(24 * density, icon.getWidth() - icon.getPaddingLeft() - icon.getPaddingRight(), 1f);
      GradientDrawable circle = (GradientDrawable)icon.getBackground();
      assertEquals(GradientDrawable.OVAL, circle.getShape());
      int background = circle.getColor().getDefaultColor();
      int foreground = icon.getImageTintList().getDefaultColor();
      assertTrue(page.name(), androidx.core.graphics.ColorUtils.calculateContrast(foreground, background) >= 4.5);
      assertTrue(page.name(), backgrounds.add(background));
      if (page == SettingsPage.QUICK) {
        assertEquals(icon.getContext().getColor(dark ? com.google.android.material.R.color.m3_ref_palette_blue_variant80
            : com.google.android.material.R.color.m3_ref_palette_blue_variant90), background);
      } else if (page == SettingsPage.ABOUT) {
        assertEquals(icon.getContext().getColor(com.google.android.material.R.color.m3_ref_palette_purple30), foreground);
        assertEquals(icon.getContext().getColor(dark ? com.google.android.material.R.color.m3_ref_palette_purple80
            : com.google.android.material.R.color.m3_ref_palette_purple90), background);
      }
    }
    assertEquals(6, backgrounds.size());
  }

  private MaterialCardView itemFor(View v) {
    while (!(v instanceof MaterialCardView)) v = (View) v.getParent();
    return (MaterialCardView) v;
  }

  private void assertTitleLayout(TextView title, TextView version) {
    View logo = title.getRootView().findViewWithTag("home_logo");
    assertTrue(logo.getHeight() >= 90 * title.getResources().getDisplayMetrics().density);
    assertEquals(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 44.5f,
        title.getResources().getDisplayMetrics())), title.getHeight());
    assertTrue(logo.getBottom() <= title.getTop());
    assertTrue(title.getBottom() <= version.getTop());
    for (View v : new View[]{logo, title, version}) {
      assertEquals(title.getLeft() + title.getRight(), v.getLeft() + v.getRight(), 1f);
    }
    for (TextView text : new TextView[]{title, version}) {
      assertEquals(1, text.getLineCount());
      assertEquals(0, text.getLayout().getEllipsisCount(0));
    }
  }

  private void assertLabelsFit(View view) {
    if (view.getVisibility() != View.VISIBLE) return;
    if (view instanceof TextView label && label.length() > 0) {
      String text = label.getText().toString();
      assertFalse(text, text.contains("\n"));
      assertTrue(text, label.getWidth() > 0 && label.getHeight() >= label.getLayout().getHeight());
      for (int i = 0; i < label.getLineCount(); i++) assertEquals(text, 0, label.getLayout().getEllipsisCount(i));
    }
    if (view instanceof ViewGroup group)
      for (int i = 0; i < group.getChildCount(); i++) assertLabelsFit(group.getChildAt(i));
  }

  @Test @Config(qualifiers = "ja-rJP-w320dp-h560dp-xhdpi")
  public void backButtonAndRotationKeepIndependentPageOffsets() throws Exception {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      settlePage();
      MainActivity activity = controller.get();
      View root = activity.getWindow().getDecorView();
      ScrollView index = (ScrollView)Reflect.get(activity, "scroll");
      index.scrollTo(0, 96);
      int indexY = index.getScrollY();
      assertTrue(indexY > 0);
      openPage(root, SettingsPage.QUICK);
      ScrollView detail = (ScrollView)Reflect.get(activity, "scroll");
      View up = root.findViewWithTag("back_QUICK");
      TextView title = (TextView)findText((View)up.getParent(), "QS とステータスバー");
      assertNotNull(title);
      assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24,
          title.getResources().getDisplayMetrics()), title.getTextSize(), .5f);
      assertLabelsFit(title);
      int upY = screenY(up);
      int titleY = screenY(title);
      int listY = screenY(detail.getChildAt(0));
      detail.scrollTo(0, 150);
      int detailY = detail.getScrollY();
      assertTrue(detailY > 0);
      assertEquals(listY - detailY, screenY(detail.getChildAt(0)));
      assertEquals(upY, screenY(up));
      assertEquals(titleY, screenY(title));
      assertTrue(screenY(detail) >= Math.max(upY + up.getHeight(), titleY + title.getHeight()));
      captureLayout(root, "settings-QUICK-scrolled-ja.png");
      controller.recreate();
      settlePage();
      activity = controller.get();
      root = activity.getWindow().getDecorView();
      assertTrue(root.findViewWithTag("combined_qs").isShown());
      assertEquals(detailY, ((ScrollView)Reflect.get(activity, "scroll")).getScrollY());
      root.findViewWithTag("back_QUICK").performClick();
      settlePage();
      assertEquals(indexY, ((ScrollView)Reflect.get(activity, "scroll")).getScrollY());
      openPage(root, SettingsPage.QUICK);
      assertEquals(detailY, ((ScrollView)Reflect.get(activity, "scroll")).getScrollY());
      assertFalse(root.findViewWithTag("quick_restart").isShown());
      root.findViewWithTag("combined_qs").performClick();
      settlePage();
      assertTrue(root.findViewWithTag("quick_restart").isShown());
      root.findViewWithTag("combined_qs").performClick();
      settlePage();
      assertFalse(root.findViewWithTag("quick_restart").isShown());
    }
  }

  private static int screenY(View view) {
    int[] position = new int[2];
    view.getLocationOnScreen(position);
    return position[1];
  }

  @Test public void widgetRestartIsLocalToLockSettingsAndReversible() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      ShadowLooper.idleMainLooper();
      View root = controller.get().getWindow().getDecorView();
      openPage(root, SettingsPage.LOCK);
      MaterialSwitch toggle = root.findViewWithTag(CombinedQsSettings.LOCK_WIDGETS);
      assertFalse(toggle.isChecked());
      assertFalse(root.findViewWithTag("widgets_restart").isShown());
      toggle.performClick();
      settlePage();
      assertTrue(root.findViewWithTag("widgets_restart").isShown());
      assertEquals(View.GONE, root.findViewWithTag("quick_restart").getVisibility());
      controller.recreate();
      settlePage();
      root = controller.get().getWindow().getDecorView();
      assertTrue(root.findViewWithTag("widgets_restart").isShown());
      root.findViewWithTag(CombinedQsSettings.LOCK_WIDGETS).performClick();
      settlePage();
      assertFalse(root.findViewWithTag("widgets_restart").isShown());
    }
  }

  @Test public void settingsRowsUseExpressiveTextButtonFeedback() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      assertRowRippleColors(controller.get());
    }
  }

  private void assertRowRippleColors(MainActivity activity) {
    View root = activity.getWindow().getDecorView();
    MaterialButton about = (MaterialButton)findText(root, activity.getString(R.string.github_project));
    ColorStateList expected = about.getRippleColor();
    MaterialCardView home = root.findViewWithTag(SettingsPage.QUICK);
    MaterialCardView status = root.findViewWithTag("system_ui_status_card");
    View setting = (View)root.findViewWithTag("combined_qs").getParent();
    View preview = root.findViewWithTag("preview_internet");
    View shape = root.findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE);
    for (ColorStateList colors : new ColorStateList[]{home.getRippleColor(), status.getRippleColor(),
        rippleColors(setting), rippleColors(preview), rippleColors(shape)}) {
      for (int state : new int[]{android.R.attr.state_pressed, android.R.attr.state_focused,
          android.R.attr.state_hovered}) {
        int[] enabled = {android.R.attr.state_enabled, state};
        assertEquals(expected.getColorForState(enabled, 0), colors.getColorForState(enabled, 0));
      }
    }
  }

  private static ColorStateList rippleColors(View row) {
    // RippleDrawable exposes setColor but has no public getter on this test SDK.
    return ReflectionHelpers.getField(row.getBackground().getConstantState(), "mColor");
  }

  @Test @Config(qualifiers = "zh-rCN-w360dp-h800dp-night-xhdpi")
  public void aboutRippleMaskCoversEachGroupedRow() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      assertRowRippleColors(controller.get());
      View root = controller.get().getWindow().getDecorView();
      settlePage();
      openPage(root, SettingsPage.ABOUT);
      for (int label : new int[]{R.string.settings_backup, R.string.check_updates, R.string.support_title,
          R.string.license_title, R.string.github_project}) {
        String name = controller.get().getString(label);
        View row = findText(root, name);
        MaterialCardView card = itemFor(row);
        Bitmap surface = drawShape(card);
        var ripple = (android.graphics.drawable.RippleDrawable) row.getBackground();
        var mask = ripple.findDrawableByLayerId(android.R.id.mask);
        assertNotNull(name, mask);
        int inset = Math.round(5 * root.getResources().getDisplayMetrics().density);
        int width = surface.getWidth(), height = surface.getHeight();
        for (boolean pressed : new boolean[]{true, false}) {
          row.setPressed(pressed);
          settlePage();
          Bitmap coverage = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
          mask.draw(new Canvas(coverage));
          for (int x : new int[]{inset, width - 1 - inset}) {
            for (int y : new int[]{inset, height - 1 - inset}) {
              if (Color.alpha(surface.getPixel(x, y)) == 255)
                assertEquals(name + " at " + x + "," + y, 255, Color.alpha(coverage.getPixel(x, y)));
            }
          }
        }
      }
    }
  }

  @Test @Config(qualifiers = "ja-rJP-w411dp-h891dp-night-xhdpi")
  public void pressedRowsFollowTheCardCorners() throws Exception {
    try (var host = new TestSystemUiReceiver();
         var controller = Robolectric.buildActivity(MainActivity.class)) {
      assertTrue(CombinedQsSettings.setEnabled(controller.get(), CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, true));
      controller.setup().visible();
      View root = controller.get().getWindow().getDecorView();
      settlePage();
      openPage(root, SettingsPage.LOCK);
      for (String key : new String[]{CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER,
          Protocol.LOCK_CAPSULE_COLORS, Protocol.LOCK_CAPSULE_TEXT}) {
        View row = (View)root.findViewWithTag(key).getParent();
        assertRippleClipped(row, key);
      }
      View first = (View)root.findViewWithTag(CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER).getParent();
      MaterialCardView card = itemFor(first);
      card.setShapeAppearanceModel(card.getShapeAppearanceModel().withCornerSize(
          28 * root.getResources().getDisplayMetrics().density));
      assertRippleClipped(first, "standalone");
    }
  }

  private void assertRippleClipped(View row, String name) {
    MaterialCardView card = itemFor(row);
    assertTrue(name, row.getBackground() instanceof android.graphics.drawable.RippleDrawable);
    Bitmap idle = drawShape(card);
    // Model a fully expanded ripple without relying on hardware animation timing.
    var background = row.getBackground();
    row.setBackgroundColor(0x33ffffff);
    Bitmap pressed = drawShape(card);
    row.setBackground(background);

    // At 5dp from each edge the 28dp corners must stay clear and the 4dp corners must fill.
    int inset = Math.round(5 * row.getResources().getDisplayMetrics().density);
    assertNotEquals(name, idle.getPixel(inset, idle.getHeight() / 2),
        pressed.getPixel(inset, idle.getHeight() / 2));
    for (int x : new int[]{0, inset, idle.getWidth() - 1 - inset, idle.getWidth() - 1}) {
      for (int y : new int[]{0, inset, idle.getHeight() - 1 - inset, idle.getHeight() - 1}) {
        int before = idle.getPixel(x, y);
        int after = pressed.getPixel(x, y);
        if (Color.alpha(before) == 0) assertEquals(name, 0, Color.alpha(after));
        else if (Color.alpha(before) == 255) assertNotEquals(name, before, after);
      }
    }
  }

  @Test public void settingsFollowSectionOrderWithRoundedOutsideCorners() throws Exception {
    try (var host = new TestSystemUiReceiver();
         var controller = Robolectric.buildActivity(MainActivity.class)) {
      host.runtime.channelsHook = true;
      host.preferences.edit().putBoolean("channels", true).apply();
      assertTrue(CombinedQsSettings.setEnabled(controller.get(), CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, true));
      controller.setup().visible();
      ShadowLooper.idleMainLooper();
      MainActivity activity = controller.get();
      View root = activity.getWindow().getDecorView();
      float density = activity.getResources().getDisplayMetrics().density;
      String[][] groups = {
          {"combined_qs", CombinedQsSettings.HOME_BATTERY, "channels", Protocol.OPLUS_HAPTICS},
          {"internet", "modes", "bluetooth", "media", "users", "privacy", "flashlight"},
          {CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER, Protocol.PIN_AUTO_CONFIRM, CombinedQsSettings.LOCK_WIDGETS,
              Protocol.LOCK_OVERFLOW,
              Protocol.LOCK_CAPSULE_COLORS, Protocol.LOCK_CAPSULE_TEXT},
          {Protocol.CLIPBOARD, CombinedQsSettings.SCREENSHOT, Protocol.CLIPBOARD_TOAST},
          {CombinedQsSettings.PERMISSION_DIALOG, CombinedQsSettings.BLUETOOTH_DETAILS, "ime",
              VpnSuggestionHook.KEY, AppInfoOpenSettingsProvider.KEY, CombinedQsSettings.SHARE_SHEET},
          {CombinedQsSettings.LAUNCHER_SHAPE, CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT, CombinedQsSettings.LAUNCHER_ICONS}
      };
      int[] position = new int[2];
      SettingsPage[] destinations = {SettingsPage.QUICK, SettingsPage.QUICK, SettingsPage.LOCK,
          SettingsPage.PREVIEWS, SettingsPage.SYSTEM, SettingsPage.LAUNCHER};
      for (int n = 0; n < groups.length; n++) {
        if (n == 0 || destinations[n] != destinations[n - 1]) {
          if (n > 0) {
            activity.getOnBackPressedDispatcher().onBackPressed();
            settlePage();
          }
          openPage(root, destinations[n]);
        }
        String[] group = groups[n];
        int previous = -1;
        ViewGroup list = (ViewGroup) itemFor(root.findViewWithTag(group[0])).getParent();
        assertEquals(group.length, list.getChildCount());
        for (int i = 0; i < group.length; i++) {
          String key = group[i];
          View control = root.findViewWithTag(key);
          if (!CombinedQsSettings.LAUNCHER_SHAPE.equals(key)) assertSwitchLabel((MaterialSwitch)control);
          MaterialCardView card = itemFor(control);
          assertSame(key, card, list.getChildAt(i));
          card.getLocationInWindow(position);
          assertTrue(key, previous < position[1]);
          previous = position[1];
          var shape = card.getShapeAppearanceModel();
          var bounds = new android.graphics.RectF(0, 0, card.getWidth(), card.getHeight());
          assertEquals(key, (i == 0 ? 28 : 4) * density, shape.getTopLeftCornerSize().getCornerSize(bounds), .5f);
          assertEquals(key, (i == group.length - 1 ? 28 : 4) * density,
              shape.getBottomRightCornerSize().getCornerSize(bounds), .5f);
          if (i > 0) assertEquals(key, Math.round(density * 2), card.getTop() - list.getChildAt(i - 1).getBottom());
          boolean plainAction = AppInfoOpenSettingsProvider.KEY.equals(key) || CombinedQsSettings.SHARE_SHEET.equals(key);
          if (Protocol.oosPanel(key) || key.equals("ime") || plainAction)
            assertTrue(card.findViewWithTag("preview_" + key).isClickable());
          if (plainAction || VpnSuggestionHook.KEY.equals(key) || CombinedQsSettings.WIDGET_EDIT.equals(key))
            assertNull(key, settingIcon((MaterialSwitch)control).getBackground());
        }
      }
      MaterialSwitch palette = root.findViewWithTag(CombinedQsSettings.LAUNCHER_ICONS);
      View shape = root.findViewWithTag(CombinedQsSettings.LAUNCHER_SHAPE);
      assertFalse(palette.isChecked());
      assertNull(settingIcon(palette).getBackground());
      MaterialSwitch presets = root.findViewWithTag(CombinedQsSettings.LAUNCHER_PRESETS);
      assertFalse(presets.isShown());
      assertNull(settingIcon(presets).getBackground());
      assertTrue(shape.isShown() && shape.isClickable());
      MaterialCardView launcher = itemFor(palette);
      assertNotSame(launcher, itemFor(shape));
      assertNotNull(((ViewGroup)shape).getChildAt(0).getBackground());
      assertSame(itemFor(shape), itemFor(presets));
      assertSame(itemFor(shape), itemFor(root.findViewWithTag(CombinedQsSettings.SYSTEM_ICON_MASK)));
      assertSame(launcher, itemFor(root.findViewWithTag("launcher_scope_status")));
      assertSame(launcher, itemFor(root.findViewWithTag("launcher_scope_retry")));
      activity.getOnBackPressedDispatcher().onBackPressed();
      settlePage();
      openPage(root, SettingsPage.QUICK);
      MaterialSwitch qs = root.findViewWithTag("combined_qs");
      var offIcon = qs.getThumbIconDrawable().getCurrent();
      qs.performClick();
      settlePage();
      assertNotSame(offIcon, qs.getThumbIconDrawable().getCurrent());
      for (String[] group : new String[][]{
          {"combined_qs", Protocol.QS_CLOCK_SECONDS, Protocol.QS_HIDE_ESTIMATE},
          {CombinedQsSettings.SCREENSHOT, CombinedQsSettings.HIDE_MIND_SPACE, CombinedQsSettings.SHOW_DELETE}}) {
        View main = root.findViewWithTag(group[0]);
        if (CombinedQsSettings.SCREENSHOT.equals(group[0])) {
          activity.getOnBackPressedDispatcher().onBackPressed();
          settlePage();
          openPage(root, SettingsPage.PREVIEWS);
          main.performClick();
          settlePage();
        }
        main.getLocationInWindow(position);
        int bottom = position[1] + main.getHeight();
        for (int i = 1; i < group.length; i++) {
          View option = root.findViewWithTag(group[i]);
          assertSame(group[i], itemFor(main), itemFor(option));
          option.getLocationInWindow(position);
          assertTrue(group[i], position[1] >= bottom);
          bottom = position[1] + option.getHeight();
          assertSwitchLabel((MaterialSwitch)option);
        }
      }
      for (int[] labels : new int[][]{
          {R.string.combined_qs, R.string.qs_clock_seconds, R.string.qs_hide_estimate},
          {R.string.lock_overflow, R.string.lock_capsule_colors, R.string.lock_capsule_text},
          {R.string.clipboard_overlay, R.string.clipboard_sync_toast},
          {R.string.screenshot_preview, R.string.screenshot_show_mind_space, R.string.screenshot_show_delete},
          {R.string.launcher_icons, R.string.launcher_shape}}) {
        SettingsPage destination = labels[0] == R.string.combined_qs ? SettingsPage.QUICK
            : labels[0] == R.string.lock_overflow ? SettingsPage.LOCK
            : labels[0] == R.string.launcher_icons ? SettingsPage.LAUNCHER : SettingsPage.PREVIEWS;
        activity.getOnBackPressedDispatcher().onBackPressed();
        settlePage();
        openPage(root, destination);
        findText(root, activity.getString(labels[0])).getLocationInWindow(position);
        int start = position[0];
        for (int i = 1; i < labels.length; i++) {
          String title = activity.getString(labels[i]);
          findText(root, title).getLocationInWindow(position);
          assertEquals(title, start, position[0]);
        }
      }
    }
  }

  private void assertSwitchLabel(MaterialSwitch toggle) {
    assertNotNull(toggle.getThumbIconDrawable());
    assertTrue(android.text.TextUtils.isEmpty(toggle.getText()));
    assertFalse(android.text.TextUtils.isEmpty(toggle.getContentDescription()));
  }

  private void assertHomeSwitches(View decor) {
    String[] settings = {"combined_qs", CombinedQsSettings.HOME_BATTERY, CombinedQsSettings.AOSP_CREDENTIAL_BOUNCER,
        CombinedQsSettings.LOCK_WIDGETS, CombinedQsSettings.APP_BUBBLES, CombinedQsSettings.WIDGET_EDIT,
        CombinedQsSettings.PERMISSION_DIALOG, CombinedQsSettings.SHARE_SHEET, AppInfoOpenSettingsProvider.KEY,
        CombinedQsSettings.BLUETOOTH_DETAILS, VpnSuggestionHook.KEY,
        CombinedQsSettings.LAUNCHER_ICONS, CombinedQsSettings.LAUNCHER_PRESETS, CombinedQsSettings.SYSTEM_ICON_MASK,
        CombinedQsSettings.SCREENSHOT, CombinedQsSettings.HIDE_MIND_SPACE, CombinedQsSettings.SHOW_DELETE};
    for (String key : Protocol.KEYS) assertTrue(key, decor.findViewWithTag(key) instanceof MaterialSwitch);
    for (String key : settings) assertTrue(key, decor.findViewWithTag(key) instanceof MaterialSwitch);
    assertEquals(Protocol.KEYS.length + settings.length, countSwitches(decor));
  }

  private int countSwitches(View v) {
    int n = v instanceof MaterialSwitch ? 1 : 0;
    if (v instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) v;
      for (int i = 0; i < g.getChildCount(); i++) n += countSwitches(g.getChildAt(i));
    }
    return n;
  }

  private View findText(View v, String text) {
    if (v instanceof TextView && text.contentEquals(((TextView) v).getText())) return v;
    if (v instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) v;
      for (int i = 0; i < group.getChildCount(); i++) {
        View found = findText(group.getChildAt(i), text);
        if (found != null) return found;
      }
    }
    return null;
  }

  private void capture(View v, String name) throws Exception {
    v.measure(
        View.MeasureSpec.makeMeasureSpec(822, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(1782, View.MeasureSpec.EXACTLY));
    v.layout(0, 0, 822, 1782);
    captureLayout(v, name);
  }

  private void captureLayout(View v, String name) throws Exception {
    Bitmap bitmap = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(bitmap));
    File dir = new File("build/screenshots");
    dir.mkdirs();
    try (FileOutputStream out = new FileOutputStream(new File(dir, name))) {
      assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
    }
    bitmap.recycle();
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.graphics.text.LineBreakConfig;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textview.MaterialTextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "zh-rTW-w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenTest {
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
    checkLanguage("Shirasagi · OPlus AOSP Panels", "Keyboard picker", "Diagnostics", "Restart System UI?", "en");
  }

  @Test
  @Config(qualifiers = "ja-rJP-w360dp-h800dp-xhdpi")
  public void japaneseHomeAndDiagnostics() throws Exception {
    checkLanguage("しらさぎ・OPlus AOSP パネル", "入力方法の選択", "診断ログ", "システム UI を再起動しますか？", "ja");
  }

  @Test
  @Config(qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
  public void simplifiedChineseHomeAndDiagnostics() throws Exception {
    checkLanguage("Shirasagi・欧加原生面板", "输入法菜单", "诊断日志", "重启系统界面？", "zh-CN");
  }

  @Test
  public void traditionalChineseHomeAndDiagnostics() throws Exception {
    checkLanguage("Shirasagi・歐加原生面板", "輸入法選單", "診斷記錄", "重啟系統介面？", "zh-TW");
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

  @Test public void secondsRowRequiresQuickSettingsAndPersistsAfterAcknowledgement() throws Exception {
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.enableCardHook();
      try (ActivityController<MainActivity> controller =
          Robolectric.buildActivity(MainActivity.class).setup().visible()) {
        ShadowLooper.idleMainLooper();
        View decor = controller.get().getWindow().getDecorView();
        MaterialSwitch seconds = decor.findViewWithTag(Protocol.QS_CLOCK_SECONDS);
        assertFalse(seconds.isChecked());
        assertFalse(seconds.isEnabled());
        decor.findViewWithTag("combined_qs").performClick();
        ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(seconds.isEnabled());
        seconds.performClick();
        assertFalse(seconds.isChecked());
        assertFalse(seconds.isEnabled());
        ShadowLooper.idleMainLooper();
        assertTrue(seconds.isChecked());
        assertTrue(host.preferences.getBoolean(Protocol.QS_CLOCK_SECONDS, false));
        controller.recreate();
        ShadowLooper.idleMainLooper();
        decor = controller.get().getWindow().getDecorView();
        seconds = decor.findViewWithTag(Protocol.QS_CLOCK_SECONDS);
        assertTrue(seconds.isChecked());
        assertTrue(seconds.isEnabled());
        decor.findViewWithTag("combined_qs").performClick();
        assertFalse(seconds.isEnabled());
        assertTrue(seconds.isChecked());
      }
    }
  }

  @Test public void clipboardAndKeyguardOptionsAreIndependentOfQuickSettings() throws Exception {
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.runtime.clipboard.ready = true;
      host.runtime.clipboardToasts.ready = true;
      host.runtime.overflow.ready = true;
      host.runtime.capsuleColors.ready = true;
      try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
        ShadowLooper.idleMainLooper();
        View root = controller.get().getWindow().getDecorView();
        assertFalse(((MaterialSwitch) root.findViewWithTag("combined_qs")).isChecked());
        for (String key : new String[]{Protocol.CLIPBOARD_TOAST, Protocol.CLIPBOARD,
            Protocol.LOCK_CAPSULE_COLORS, Protocol.LOCK_OVERFLOW}) {
          MaterialSwitch toggle = root.findViewWithTag(key);
          assertTrue(toggle.isEnabled());
          assertFalse(toggle.isChecked());
          toggle.performClick();
          ShadowLooper.idleMainLooper();
          assertTrue(toggle.isChecked());
          assertTrue(host.preferences.getBoolean(key, false));
          if (key.equals(Protocol.CLIPBOARD_TOAST)) assertFalse(host.preferences.getBoolean(Protocol.CLIPBOARD, false));
          if (key.equals(Protocol.LOCK_CAPSULE_COLORS)) assertFalse(host.preferences.getBoolean(Protocol.LOCK_OVERFLOW, false));
        }
        assertFalse(host.preferences.getBoolean("notification_cards", false));
      }
    }
  }

  @Test public void screenshotListOptionsSurviveRecreationWithoutSystemUi() throws Exception {
    try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      ShadowLooper.idleMainLooper();
      View root = controller.get().getWindow().getDecorView();
      MaterialSwitch hide = root.findViewWithTag(CombinedQsSettings.HIDE_MIND_SPACE);
      MaterialSwitch trash = root.findViewWithTag(CombinedQsSettings.SHOW_DELETE);
      assertFalse(hide.isEnabled());
      assertFalse(trash.isEnabled());
      assertFalse(hide.isChecked());
      assertFalse(trash.isChecked());
      root.findViewWithTag(CombinedQsSettings.SCREENSHOT).performClick();
      assertTrue(hide.isEnabled());
      assertTrue(trash.isEnabled());
      hide.performClick();
      assertFalse(trash.isChecked());
      controller.recreate();
      ShadowLooper.idleMainLooper();
      root = controller.get().getWindow().getDecorView();
      hide = root.findViewWithTag(CombinedQsSettings.HIDE_MIND_SPACE);
      trash = root.findViewWithTag(CombinedQsSettings.SHOW_DELETE);
      assertTrue(hide.isChecked());
      assertFalse(trash.isChecked());
      trash.performClick();
      assertTrue(CombinedQsSettings.enabled(controller.get(), CombinedQsSettings.SHOW_DELETE));
      assertTrue(CombinedQsSettings.enabled(controller.get(), CombinedQsSettings.HIDE_MIND_SPACE));
      trash.requestRectangleOnScreen(new android.graphics.Rect(0, 0, trash.getWidth(), trash.getHeight()), true);
      capture(root, "screenshot-settings.png");
    }
  }

  @Test public void inactiveCardHookKeepsAnOffSwitchDisabled() throws Exception {
    try (TestSystemUiReceiver host = new TestSystemUiReceiver();
        ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      ShadowLooper.idleMainLooper();
      MaterialSwitch toggle = controller.get().getWindow().getDecorView().findViewWithTag("notification_cards");
      assertFalse(toggle.isEnabled());
      assertFalse(toggle.isChecked());
      assertFalse(host.preferences.contains("notification_cards"));
    }
  }

  @Test public void notificationCardSwitchWaitsForAcknowledgementAndSurvivesReopening() throws Exception {
    try (TestSystemUiReceiver host = new TestSystemUiReceiver()) {
      host.enableCardHook();
      try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
        ShadowLooper.idleMainLooper();
        MaterialSwitch toggle = controller.get().getWindow().getDecorView().findViewWithTag("notification_cards");
        assertTrue(toggle.isEnabled());
        assertFalse(toggle.isChecked());
        toggle.performClick();
        assertFalse(toggle.isChecked());
        assertFalse(toggle.isEnabled());
        ShadowLooper.idleMainLooper();
        assertTrue(toggle.isChecked());
        assertTrue(toggle.isEnabled());
        assertTrue(host.preferences.getBoolean("notification_cards", false));
        controller.recreate();
        ShadowLooper.idleMainLooper();
        toggle = controller.get().getWindow().getDecorView().findViewWithTag("notification_cards");
        assertTrue(toggle.isChecked());
      }
    }
  }

  @Test
  public void combinedQsCanBeEnabledAndRevertedWhileSystemUiIsOffline() {
    try (ActivityController<MainActivity> controller =
        Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      ShadowLooper.idleMainLooper();
      View decor = activity.getWindow().getDecorView();
      MaterialSwitch toggle = decor.findViewWithTag("combined_qs");
      assertNotNull(toggle);
      assertFalse(toggle.isChecked());
      assertFalse(readCombinedSetting(activity));
      toggle.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(readCombinedSetting(activity));
      for (String feature : Protocol.KEYS)
        assertEquals(feature, !Protocol.oosPanel(feature), decor.findViewWithTag(feature).isShown());
      controller.recreate();
      ShadowLooper.idleMainLooper();
      toggle = controller.get().getWindow().getDecorView().findViewWithTag("combined_qs");
      assertTrue(toggle.isChecked());
      toggle.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertFalse(readCombinedSetting(controller.get()));
      for (String feature : Protocol.KEYS)
        assertTrue(feature, controller.get().getWindow().getDecorView().findViewWithTag(feature).isShown());
      assertNull(controller.get().getContentResolver().call(CombinedQsSettings.URI, "set", null, null));
    }
  }

  @Test public void optionsCanReopenBeforeTheCollapseFinishes() {
    try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = controller.get();
      View decor = activity.getWindow().getDecorView();
      MaterialSwitch toggle = decor.findViewWithTag("combined_qs");
      View inputMethod = decor.findViewWithTag("ime");
      View net = decor.findViewWithTag("internet");
      toggle.performClick();
      ShadowLooper.idleMainLooper(80, java.util.concurrent.TimeUnit.MILLISECONDS);
      toggle.performClick();
      ShadowLooper.idleMainLooper(400, java.util.concurrent.TimeUnit.MILLISECONDS);
      assertTrue(net.isShown());
      assertTrue(findText(decor, activity.getString(R.string.section_oos)).isShown());
      assertTrue(findText(decor, activity.getString(R.string.try_hint)).isShown());
      assertTrue(inputMethod.isShown());
      assertFalse(readCombinedSetting(activity));
      assertStatus(decor, R.string.offline);
    }
  }

  private static void assertStatus(View decor, int message) {
    TextView status = decor.findViewWithTag("system_ui_status");
    assertEquals(status.getResources().getString(message), status.getText().toString());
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
        dialog.dismiss();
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
      assertEquals(shortName + "\u2002" + version + (ci ? "\u00a0CI" : ""), heading.getText().toString());
      var spans = (android.text.Spanned) heading.getText();
      assertEquals(ci ? 1 : 0, spans.getSpans(0, spans.length(), CiBadge.class).length);
      String spokenVersion = activity.getString(R.string.installed_version, version);
      assertEquals(shortName + " " + spokenVersion + (ci ? " CI" : ""), heading.getContentDescription().toString());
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
      assertEquals(1, heading.getLineCount());
      assertTrue(heading.getLayout().getPrimaryHorizontal(shortName.length() + 1)
          > heading.getLayout().getPrimaryHorizontal(shortName.length()));
      assertTrue(heading.getLayout().getLineRight(0) <= heading.getWidth());
      assertEquals(0, heading.getLayout().getEllipsisCount(0));
      View help = decor.findViewWithTag("help");
      assertEquals(activity.getString(R.string.help_title), help.getContentDescription());
      ViewGroup toolbar = (ViewGroup) heading.getParent();
      assertSame(help, toolbar.getChildAt(toolbar.getChildCount() - 1));
      assertTrue(help.getRight() <= toolbar.getWidth());
      assertTrue(help.getWidth() >= 48 * activity.getResources().getDisplayMetrics().density);
      assertNotNull(findText(decor, picker));
      assertNotNull(findText(decor, activity.getString(R.string.privacy)));
      assertNotNull(findText(decor, activity.getString(R.string.try_hint)));
      assertHomeSwitches(decor);
      assertLabelsFit((View)heading.getParent().getParent());
      TextView sync = (TextView) findText(decor, activity.getString(R.string.clipboard_sync_toast));
      TextView capsule = (TextView) findText(decor, activity.getString(R.string.lock_capsule_colors));
      TextView summary = (TextView) findText(decor, activity.getString(R.string.combined_desc));
      for (TextView label : new TextView[] {summary, sync, capsule}) {
        assertEquals(Layout.BREAK_STRATEGY_SIMPLE, label.getBreakStrategy());
        assertEquals("ja".equals(tag) ? LineBreakConfig.LINE_BREAK_WORD_STYLE_PHRASE
            : LineBreakConfig.LINE_BREAK_WORD_STYLE_NONE, label.getLineBreakWordStyle());
      }
      int narrowLines = sync.getLineCount() + capsule.getLineCount() + summary.getLineCount();
      capture(decor, (ci ? "ci-" : "locale-") + tag + ".png");
      assertLabelsFit((View) heading.getParent().getParent());
      assertTrue(sync.getLineCount() + capsule.getLineCount() + summary.getLineCount() < narrowLines);
      help.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog notes = (AlertDialog) ShadowDialog.getLatestDialog();
      View panel = notes.getWindow().getDecorView();
      assertNotNull(findText(panel, activity.getString(R.string.help_title)));
      assertNotNull(findText(panel, activity.getString(R.string.help_scope)));
      assertNotNull(findText(panel, activity.getString(R.string.help_companions)));
      assertNotNull(findText(panel, "MYFC"));
      assertNotNull(findText(panel, "COE"));
      panel.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(1782, View.MeasureSpec.AT_MOST));
      panel.layout(0, 0, width, panel.getMeasuredHeight());
      captureLayout(panel, "help-" + tag + ".png");
      notes.dismiss();
      ShadowLooper.idleMainLooper();
      if ("ja".equals(tag)) {
        sync.requestRectangleOnScreen(new android.graphics.Rect(0, 0, sync.getWidth(), sync.getHeight()), true);
        capture(decor, "clipboard-settings-ja.png");
      }
      View restart = decor.findViewWithTag("restart_ui");
      assertEquals(activity.getString(R.string.restart_ui), restart.getContentDescription());
      restart.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
      assertTrue(dialog.isShowing());
      assertNotNull(findText(dialog.getWindow().getDecorView(), confirm));
      dialog.dismiss();
      Method showLog = MainActivity.class.getDeclaredMethod("showDiagnostics");
      showLog.setAccessible(true);
      showLog.invoke(activity);
      ShadowLooper.idleMainLooper();
      assertNotNull(findText(activity.getWindow().getDecorView(), log));
      assertTrue(activity.getString(R.string.status_hooks, 1,2,3,4,5,6,7,8,9,10).contains("10"));
    }
  }

  @Test
  public void diagnosticHistoryRendersInTheLanguageOfTheReader() throws Exception {
    Class<?> type = Class.forName("dev.oos.nativepanels.PanelRuntime$Event");
    java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor(int.class, Object[].class);
    constructor.setAccessible(true);
    Object name = constructor.newInstance(R.string.modes, new Object[0]);
    Object event = constructor.newInstance(R.string.hook_state, new Object[]{name, true});
    Method format = type.getDeclaredMethod("format", android.content.res.Resources.class);
    format.setAccessible(true);
    String[][] cases = {
      {"ja", "サイレント モードの置き換え：有効"},
      {"en", "Do Not Disturb shortcut replacement: On"},
      {"zh-Hans", "勿扰模式入口替换：已启用"},
      {"zh-Hant", "勿擾模式入口替換：已啟用"}
    };
    for (String[] pair : cases) {
      android.content.res.Configuration config = new android.content.res.Configuration();
      config.setLocale(java.util.Locale.forLanguageTag(pair[0]));
      android.content.Context ctx = org.robolectric.RuntimeEnvironment.getApplication()
          .createConfigurationContext(config);
      assertEquals(pair[1], format.invoke(event, ctx.getResources()));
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
      assertNotNull(findText(decor, "輸入法選單"));
      assertEquals("輸入法選單 · 開啟選單", decor.findViewWithTag("preview_ime").getContentDescription());
      assertNotNull(findText(decor, "長按通知管理通知頻道"));
      assertNull(findText(decor, "OOS  /  ANDROID"));
      View restart = decor.findViewWithTag("restart_ui");
      assertEquals("重啟系統介面", restart.getContentDescription());
      assertEquals(1, ((ViewGroup)restart.getParent()).indexOfChild(restart));
      capture(decor, dark ? "home-dark.png" : "home-light.png");
      Field scrollField = MainActivity.class.getDeclaredField("scroll");
      scrollField.setAccessible(true);
      ScrollView scroll = (ScrollView) scrollField.get(activity);
      assertEquals(MaterialColors.getColor(scroll, com.google.android.material.R.attr.colorSurfaceContainer),
          ((ColorDrawable) scroll.getBackground()).getColor());
      int surface = MaterialColors.getColor(scroll, com.google.android.material.R.attr.colorSurfaceBright);
      for (String key : new String[]{"combined_qs", Protocol.LOCK_CAPSULE_COLORS}) {
        MaterialCardView card = itemFor(scroll.findViewWithTag(key));
        assertEquals(key, surface, card.getCardBackgroundColor().getDefaultColor());
      }
      scroll.scrollTo(0, scroll.getChildAt(0).getHeight());
      capture(decor, dark ? "home-bottom-dark.png" : "home-bottom-light.png");
      restart.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
      assertTrue(confirmation.isShowing());
      confirmation.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(confirmation.isShowing());
      Method log = MainActivity.class.getDeclaredMethod("showDiagnostics");
      log.setAccessible(true);
      log.invoke(activity);
      ShadowLooper.idleMainLooper();
      capture(
          activity.getWindow().getDecorView(),
          dark ? "diagnostics-dark.png" : "diagnostics-light.png");
    }
  }

  private MaterialCardView itemFor(View v) {
    while (!(v instanceof MaterialCardView)) v = (View) v.getParent();
    return (MaterialCardView) v;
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

  @Test public void settingsFollowSectionOrderWithRoundedOutsideCorners() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      ShadowLooper.idleMainLooper();
      MainActivity activity = controller.get();
      View root = activity.getWindow().getDecorView();
      float density = activity.getResources().getDisplayMetrics().density;
      String[][] groups = {
          {"combined_qs", Protocol.QS_CLOCK_SECONDS, CombinedQsSettings.HOME_BATTERY},
          {"internet", "modes", "bluetooth", "media", "users", "privacy", "flashlight"},
          {"notification_cards", "channels", Protocol.LOCK_OVERFLOW, Protocol.LOCK_CAPSULE_COLORS},
          {Protocol.CLIPBOARD, Protocol.CLIPBOARD_TOAST, CombinedQsSettings.SCREENSHOT, CombinedQsSettings.HIDE_MIND_SPACE,
              CombinedQsSettings.SHOW_DELETE},
          {CombinedQsSettings.PERMISSION_DIALOG, CombinedQsSettings.BLUETOOTH_DETAILS, "ime",
              CombinedQsSettings.LAUNCHER_ICONS}
      };
      int[] position = new int[2];
      int previous = -1;
      for (String[] group : groups) {
        ViewGroup list = (ViewGroup) itemFor(root.findViewWithTag(group[0])).getParent();
        assertEquals(group.length, list.getChildCount());
        for (int i = 0; i < group.length; i++) {
          String key = group[i];
          MaterialSwitch toggle = root.findViewWithTag(key);
          assertTrue(key, android.text.TextUtils.isEmpty(toggle.getText()));
          assertFalse(key, android.text.TextUtils.isEmpty(toggle.getContentDescription()));
          MaterialCardView card = itemFor(toggle);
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
          if (Protocol.oosPanel(key) || key.equals("ime"))
            assertTrue(card.findViewWithTag("preview_" + key).isClickable());
        }
      }
      View about = findText(root, activity.getString(R.string.section_about));
      about.getLocationInWindow(position);
      assertTrue(previous < position[1]);
    }
  }

  private void assertHomeSwitches(View decor) {
    String[] settings = {"combined_qs", CombinedQsSettings.HOME_BATTERY,
        CombinedQsSettings.PERMISSION_DIALOG, CombinedQsSettings.BLUETOOTH_DETAILS,
        CombinedQsSettings.LAUNCHER_ICONS, CombinedQsSettings.SCREENSHOT,
        CombinedQsSettings.HIDE_MIND_SPACE, CombinedQsSettings.SHOW_DELETE};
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

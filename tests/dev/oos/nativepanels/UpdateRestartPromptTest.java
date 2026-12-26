package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageInfo;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class UpdateRestartPromptTest {
  private static final String LEGACY_TAG = "module-update-restart";

  @Test public void upgradeOnlyShowsInlineRestartUntilCompatibleHostReplies() throws Exception {
    Context context = RuntimeEnvironment.getApplication();
    PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
    info.firstInstallTime = 1000;
    info.lastUpdateTime = 2000;
    shadowOf(context.getPackageManager()).installPackage(info);
    var prefs = context.getSharedPreferences("update_restart_prompt", Context.MODE_PRIVATE);
    prefs.edit().putLong("seen_version", BuildConfig.VERSION_CODE)
        .putString("seen_system_ui_revision", "older").commit();
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      assertStatus(ui.get(), R.string.restart_required);
      ui.recreate().visible();
      assertStatus(ui.get(), R.string.restart_required);
      assertEquals("older", prefs.getString("seen_system_ui_revision", null));
    }
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      assertStatus(ui.get(), R.string.restart_required);
      try (var host = new TestSystemUiReceiver()) {
        ui.pause().resume();
        assertStatus(ui.get(), R.string.connected);
        assertEquals(BuildConfig.SYSTEM_UI_REVISION, prefs.getString("seen_system_ui_revision", null));
      }
      ui.pause().resume();
      assertStatus(ui.get(), R.string.offline);
    }
  }

  @Test public void newApkAloneDoesNotRequireRestart() throws Exception {
    Context context = RuntimeEnvironment.getApplication();
    var prefs = context.getSharedPreferences("update_restart_prompt", Context.MODE_PRIVATE);
    prefs.edit().putLong("seen_version", BuildConfig.VERSION_CODE - 1)
        .putString("seen_system_ui_revision", BuildConfig.SYSTEM_UI_REVISION).commit();
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      assertStatus(ui.get(), R.string.offline);
    }
    prefs.edit().putString("seen_system_ui_revision", "older").commit();
    try (var host = new TestSystemUiReceiver();
        var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      assertStatus(ui.get(), R.string.connected);
    }
  }

  private static void assertStatus(MainActivity activity, int message) throws Exception {
    ShadowLooper.idleMainLooper();
    TextView title = activity.getWindow().getDecorView().findViewWithTag("system_ui_status");
    assertEquals(activity.getString(message), title.getText().toString());
    assertQuiet(activity);
  }

  @Test public void restoredLegacyPromptDisappearsWithoutShowingADialog() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      var legacy = new UpdateRestartPrompt();
      legacy.showNow(ui.get().getSupportFragmentManager(), LEGACY_TAG);
      assertNull(legacy.getDialog());
      ShadowLooper.idleMainLooper();
      assertQuiet(ui.get());
    }
  }

  @Test public void toolbarStillOffersManualRestartWithConfirmation() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = ui.get();
      ShadowLooper.idleMainLooper();
      View manual = activity.getWindow().getDecorView().findViewWithTag("restart_ui");
      assertEquals(activity.getString(R.string.restart_ui), manual.getContentDescription());
      assertTrue(manual.isEnabled());
      manual.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
      assertTrue(confirmation.isShowing());
      assertEquals(activity.getString(R.string.restart),
          confirmation.getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
      confirmation.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(confirmation.isShowing());
      assertQuiet(activity);
    }
  }

  private static void assertQuiet(MainActivity activity) throws Exception {
    assertNull(activity.getSupportFragmentManager().findFragmentByTag(LEGACY_TAG));
    assertFalse(Reflect.field(MainActivity.class, "restarting").getBoolean(activity));
    assertFalse(ShadowDialog.getShownDialogs().stream().anyMatch(android.app.Dialog::isShowing));
  }
}

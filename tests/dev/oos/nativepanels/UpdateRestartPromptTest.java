package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewGroup;
import com.google.android.material.button.MaterialButton;
import dev.oos.nativepanels.RootRestart.Host;
import java.util.List;
import java.util.Set;
import java.util.ArrayList;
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

  @Test public void toolbarOffersRestartScopesEvenWithoutAnUpdate() throws Exception {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = ui.get();
      ShadowLooper.idleMainLooper();
      View manual = activity.getWindow().getDecorView().findViewWithTag("restart_ui");
      assertEquals(activity.getString(R.string.restart_scopes), manual.getContentDescription());
      assertTrue(manual.isEnabled());
      manual.performClick();
      ShadowLooper.idleMainLooper();
      AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
      assertTrue(confirmation.isShowing());
      MaterialButton all = (MaterialButton)confirmation.getButton(DialogInterface.BUTTON_NEGATIVE);
      MaterialButton cancel = (MaterialButton)confirmation.getButton(DialogInterface.BUTTON_POSITIVE);
      assertEquals(activity.getString(R.string.restart_all), all.getText().toString());
      assertEquals(activity.getString(R.string.cancel), cancel.getText().toString());
      assertTrue(all.getStrokeWidth() > 0);
      assertEquals(0, cancel.getStrokeWidth());
      ViewGroup bar = (ViewGroup)all.getParent();
      assertSame(bar, cancel.getParent());
      assertTrue(bar.indexOfChild(all) < bar.indexOfChild(cancel));
      cancel.performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(confirmation.isShowing());
      assertQuiet(activity);
    }
  }

  @Test public void selectorsAreOutlinedAndRestartOnlyTheChosenGrantedProcessesWithoutConfirmation() {
    try (var ui = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      MainActivity activity = ui.get();
      ShadowLooper.idleMainLooper();
      var grants = List.of("com.android.settings", "com.oplus.wirelesssettings", "com.oplus.screenshot",
          "com.android.permissioncontroller", "com.google.android.permissioncontroller", "system");
      var calls = new ArrayList<Set<Host>>();
      for (int action : new int[]{R.string.scope_settings, R.string.scope_screenshot, R.string.restart_all}) {
        RestartDialog.show(activity, grants, PermissionControllerHost.ANDROID, calls::add);
        ShadowLooper.idleMainLooper();
        AlertDialog dialog = (AlertDialog)ShadowDialog.getLatestDialog();
        ViewGroup decor = (ViewGroup)dialog.getWindow().getDecorView();
        for (int label : RestartDialog.choices(grants, PermissionControllerHost.ANDROID).keySet()) {
          MaterialButton target = button(decor, activity.getString(label));
          assertNotNull(target);
          assertNotNull(target.getIcon());
          assertTrue(target.getStrokeWidth() > 0);
          if (label == R.string.scope_launcher) assertFalse(target.isEnabled());
        }
        button(decor, activity.getString(action)).performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(dialog.isShowing());
        assertSame(dialog, ShadowDialog.getLatestDialog());
      }
      assertEquals(List.of(Set.of(Host.SETTINGS, Host.WIRELESS), Set.of(Host.SCREENSHOT),
          Set.of(Host.UI, Host.SETTINGS, Host.WIRELESS, Host.SCREENSHOT, Host.ANDROID_PERMISSION)), calls);
      assertTrue(RestartDialog.choices(grants, null).get(R.string.scope_permission).isEmpty());
      assertEquals(Set.of(Host.GOOGLE_PERMISSION),
          RestartDialog.choices(grants, PermissionControllerHost.GOOGLE).get(R.string.scope_permission));
    }
  }

  private static MaterialButton button(ViewGroup group, String label) {
    for (int i = 0; i < group.getChildCount(); i++) {
      View child = group.getChildAt(i);
      if (child instanceof MaterialButton b && label.contentEquals(b.getText())) return b;
      if (child instanceof ViewGroup nested) {
        MaterialButton found = button(nested, label);
        if (found != null) return found;
      }
    }
    return null;
  }

  private static void assertQuiet(MainActivity activity) throws Exception {
    assertNull(activity.getSupportFragmentManager().findFragmentByTag(LEGACY_TAG));
    assertFalse(Reflect.field(MainActivity.class, "restarting").getBoolean(activity));
    assertFalse(ShadowDialog.getShownDialogs().stream().anyMatch(android.app.Dialog::isShowing));
  }
}

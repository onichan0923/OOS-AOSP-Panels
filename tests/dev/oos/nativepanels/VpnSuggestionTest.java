package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.view.View;
import com.google.android.material.materialswitch.MaterialSwitch;
import io.github.libxposed.api.XposedInterface;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class VpnSuggestionTest {
  private static final String KEY = VpnSuggestionHook.KEY;
  private final PanelApplication app = (PanelApplication)RuntimeEnvironment.getApplication();

  public static class Prompt extends Activity {
    ComponentName component = VpnSuggestionHook.DIALOG;
    @Override public ComponentName getComponentName() { return component; }
  }

  @Test public void onlyTheSuggestionFinishesBeforeItsPostedDialogAndChangesApplyLive() {
    var prefs = CombinedQsSettings.settings(app);
    var module = HostPreferencesTest.framework(XposedInterface.PROP_CAP_REMOTE, () -> prefs);
    assertFalse(CombinedQsSettings.enabled(app, KEY));
    for (boolean hide : new boolean[]{false, true, false}) {
      assertTrue(CombinedQsSettings.setEnabled(app, KEY, hide));
      try (var screen = Robolectric.buildActivity(Prompt.class).create()) {
        Prompt prompt = screen.get();
        boolean[] shown = {false};
        prompt.getWindow().getDecorView().post(() -> {
          if (!prompt.isFinishing() && !prompt.isDestroyed()) shown[0] = true;
        });
        VpnSuggestionHook.afterCreate(module, prompt);
        assertEquals(hide, prompt.isFinishing());
        if (!hide) screen.start().resume().visible();
        ShadowLooper.idleMainLooper();
        assertEquals(!hide, shown[0]);
      }
    }
    assertTrue(CombinedQsSettings.setEnabled(app, KEY, true));
    try (var screen = Robolectric.buildActivity(Prompt.class).create()) {
      Prompt prompt = screen.get();
      prompt.component = new ComponentName("com.oplus.nas", "com.oplus.nas.data.esim.EsimDisconnectNetworkDialog");
      VpnSuggestionHook.afterCreate(module, prompt);
      assertFalse(prompt.isFinishing());
      prompt.component = new ComponentName("com.android.vpndialogs", "com.android.vpndialogs.ConfirmDialog");
      VpnSuggestionHook.afterCreate(module, prompt);
      assertFalse(prompt.isFinishing());
    }
  }

  private void installHost(int flags) {
    PackageInfo host = new PackageInfo();
    host.packageName = VpnSuggestionHook.PACKAGE;
    host.applicationInfo = new ApplicationInfo();
    host.applicationInfo.packageName = host.packageName;
    host.applicationInfo.flags = flags;
    ActivityInfo dialog = new ActivityInfo();
    dialog.packageName = host.packageName;
    dialog.name = VpnSuggestionHook.DIALOG.getClassName();
    dialog.applicationInfo = host.applicationInfo;
    dialog.exported = false;
    host.activities = new ActivityInfo[]{dialog};
    shadowOf(app.getPackageManager()).installPackage(host);
  }

  @Test public void onlyExplicitEnableOnASupportedDeviceRequestsNetworkServices() {
    var scope = app.vpnScope();
    var requests = new ArrayList<String>();
    scope.bind(new OptionalSettingsScope.Backend() {
      public List<String> scope() { return requests; }
      public void request(List<String> missing, OptionalSettingsScope.Result result) {
        requests.addAll(missing);
        result.approved(missing);
      }
    });
    try (var screen = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      View root = screen.get().getWindow().getDecorView();
      MaterialSwitch toggle = root.findViewWithTag(KEY);
      assertFalse(toggle.isChecked());
      toggle.performClick();
      assertFalse(toggle.isChecked());
      assertFalse(CombinedQsSettings.enabled(app, KEY));
      assertTrue(requests.isEmpty());

      installHost(0);
      assertFalse(VpnSuggestionHook.supported(app));
      installHost(ApplicationInfo.FLAG_SYSTEM);
      assertTrue(VpnSuggestionHook.supported(app));
      assertTrue(requests.isEmpty());
      toggle.performClick();
      ShadowLooper.idleMainLooper();
      assertEquals(List.of("com.oplus.nas"), requests);
      assertEquals(OptionalSettingsScope.State.ADDED, scope.state());
      assertEquals(View.GONE, root.findViewWithTag("vpn_scope_retry").getVisibility());
      assertNull(root.findViewWithTag("vpn_restart"));
      toggle.performClick();
      assertEquals(OptionalSettingsScope.State.OFF, scope.state());
      assertEquals(1, requests.size());
    }
  }
}

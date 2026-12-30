package dev.oos.nativepanels;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.Parcel;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ModesSettingsTest {
  @Test
  public void longPressKeepsTheNativeLaunchCoroutineEvenWhenSettingsCannotResolve() throws Throwable {
    Context context = RuntimeEnvironment.getApplication();
    var panel = new PanelRuntime(null, getClass().getClassLoader()).modes;
    var delegate = new Object() {
      final Dialog dialog = new Dialog(context);
      Dialog getCurrentDialog() { return dialog; }
      Context getContext() { return context; }
    };
    Reflect.field(ModesPanel.class, "delegate").set(panel, delegate);
    Reflect.field(ModesPanel.class, "ownedDialog").set(panel, delegate.dialog);
    Intent rule = new Intent(OosModesSettings.RULE_ACTION)
        .putExtra("android.provider.extra.AUTOMATIC_ZEN_RULE_ID", "sample");
    var calls = new ArrayList<Intent>();
    var chain = (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getThisObject" -> delegate;
          case "getArg" -> rule;
          case "proceed" -> {
            calls.add(args == null ? rule : (Intent) ((Object[]) args[0])[0]);
            yield null;
          }
          default -> throw new AssertionError(method);
        });

    panel.launchFromDialog(chain);
    assertSame(rule, calls.get(0));
    var packages = shadowOf(context.getPackageManager());
    var component = OosModesSettings.explicitMain().getComponent();
    var resolved = new ResolveInfo();
    resolved.activityInfo = packages.addActivityIfNotPresent(component);
    resolved.activityInfo.exported = true;
    packages.addResolveInfoForIntent(OosModesSettings.explicitMain(), resolved);
    panel.launchFromDialog(chain);
    assertEquals(component, calls.get(1).getComponent());
    packages.addResolveInfoForIntent(OosModesSettings.main(), resolved);
    panel.launchFromDialog(chain);
    assertTrue(OosModesSettings.main().filterEquals(calls.get(2)));
    assertNull(calls.get(2).getExtras());
    assertEquals(OosModesSettings.RULE_ACTION, rule.getAction());

    Reflect.field(ModesPanel.class, "ownedDialog").set(panel, null);
    panel.launchFromDialog(chain);
    assertSame(rule, calls.get(3));
    assertEquals(4, calls.size());
  }

  @Test
  public void matchesOosOwnDndPreferenceContractAfterParceling() {
    Parcel p = Parcel.obtain();
    try {
      OosModesSettings.main().writeToParcel(p, 0);
      p.setDataPosition(0);
      Intent outgoing = Intent.CREATOR.createFromParcel(p);
      // Exact consumer contract from the supplied OplusZenModePreferenceController.
      assertEquals("android.settings.ZEN_MODE_SETTINGS", outgoing.getAction());
      assertEquals("com.oplus.notificationmanager", outgoing.getPackage());
      assertNull(outgoing.getComponent());
      assertNull(outgoing.getExtras());
    } finally {
      p.recycle();
    }
  }

  @Test
  public void fallbackMatchesOosSettingsPluginWithoutInventingRuleExtras() {
    Intent outgoing = OosModesSettings.explicitMain();
    assertEquals(Intent.ACTION_MAIN, outgoing.getAction());
    assertEquals("com.oplus.notificationmanager", outgoing.getComponent().getPackageName());
    assertEquals(
        "com.oplus.zenmode.zenmodesettings.ZenModeSettingsActivity",
        outgoing.getComponent().getClassName());
    assertEquals(Intent.FLAG_ACTIVITY_CLEAR_TOP, outgoing.getFlags());
    assertNull(outgoing.getExtras());
  }

  @Test
  public void unrelatedSettingsAndPolicyAccessKeepTheirNativeRouting() {
    assertTrue(OosModesSettings.handles(new Intent("android.settings.ZEN_MODE_SETTINGS")));
    assertTrue(
        OosModesSettings.handles(new Intent("android.settings.AUTOMATIC_ZEN_RULE_SETTINGS")));
    assertFalse(
        OosModesSettings.handles(
            new Intent("android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS")));
    assertFalse(OosModesSettings.handles(new Intent("android.settings.WIFI_SETTINGS")));
    assertFalse(OosModesSettings.handles(null));
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import com.google.android.material.materialswitch.MaterialSwitch;
import java.util.function.Supplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SystemUiStartupSettingsTest {
  private static final String QS = CombinedQsSettings.QUERY;
  private static final String BATTERY = CombinedQsSettings.HOME_BATTERY;
  private static final Supplier<Bundle> OFFLINE = () -> {
    throw new IllegalArgumentException("Unknown authority " + CombinedQsSettings.AUTHORITY);
  };

  @Test public void noPriorChoicePreservesTheOriginalStartupFailure() {
    Context host = RuntimeEnvironment.getApplication();
    assertThrows(IllegalArgumentException.class, () -> SystemUiStartupSettings.read(host, QS, OFFLINE));
    assertThrows(IllegalStateException.class, () -> SystemUiStartupSettings.read(host, QS, () -> null));
  }

  @Test public void workingProviderSeedsCacheAndExplicitOffSupersedesPriorOn() {
    Context host = RuntimeEnvironment.getApplication();
    Bundle result = new Bundle();
    result.putBoolean(QS, true);
    var live = SystemUiStartupSettings.read(host, QS, () -> result);
    assertTrue(live.enabled());
    assertEquals("provider", live.source());
    var cached = SystemUiStartupSettings.read(host, QS, OFFLINE);
    assertTrue(cached.enabled());
    assertTrue(cached.source().contains("Unknown authority"));
    assertTrue(SystemUiStartupSettings.read(host, QS, () -> Bundle.EMPTY).enabled());
    assertThrows(IllegalArgumentException.class, () -> SystemUiStartupSettings.read(host, BATTERY, OFFLINE));
    result.putBoolean(QS, false);
    assertFalse(SystemUiStartupSettings.read(host, QS, () -> result).enabled());
    assertFalse(SystemUiStartupSettings.read(host, QS, OFFLINE).enabled());
  }

  @Test public void storageFailureDoesNotInvalidateALiveChoice() {
    Context host = new ContextWrapper(RuntimeEnvironment.getApplication()) {
      @Override public Context createDeviceProtectedStorageContext() {
        throw new IllegalStateException("No storage");
      }
    };
    Bundle result = new Bundle();
    result.putBoolean(QS, true);
    assertTrue(SystemUiStartupSettings.read(host, QS, () -> result).enabled());
    SystemUiStartupSettings.remember(host, new Intent().putExtra(QS, true).putExtra(BATTERY, false));
  }

  @Test public void openingAppAndChangingSwitchesSyncsBothEvenWithoutAPreviousProviderRead() throws Exception {
    Context app = RuntimeEnvironment.getApplication();
    assertTrue(CombinedQsSettings.setEnabled(app, QS, true));
    try (var host = new TestSystemUiReceiver();
         var controller = Robolectric.buildActivity(MainActivity.class).setup().visible()) {
      ShadowLooper.idleMainLooper();
      assertTrue(SystemUiStartupSettings.read(app, QS, OFFLINE).enabled());
      assertFalse(SystemUiStartupSettings.read(app, BATTERY, OFFLINE).enabled());
      View decor = controller.get().getWindow().getDecorView();
      ((MaterialSwitch) decor.findViewWithTag("combined_qs")).performClick();
      ShadowLooper.idleMainLooper();
      assertFalse(SystemUiStartupSettings.read(app, QS, OFFLINE).enabled());
      assertFalse(SystemUiStartupSettings.read(app, BATTERY, OFFLINE).enabled());
      ((MaterialSwitch) decor.findViewWithTag(BATTERY)).performClick();
      ShadowLooper.idleMainLooper();
      host.runtime.handleCommand(new Intent().putExtra("command", "status").putExtra(QS, true));
    }
    assertFalse(SystemUiStartupSettings.read(app, QS, OFFLINE).enabled());
    assertTrue(SystemUiStartupSettings.read(app, BATTERY, OFFLINE).enabled());
  }
}

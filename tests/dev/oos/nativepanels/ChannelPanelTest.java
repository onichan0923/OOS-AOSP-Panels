package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ChannelPanelTest {
  static class Menu {
    static class $ExternalSyntheticLambda8 { Object invoke() { return this; } }
    static class $ExternalSyntheticLambda9 { Object invoke(int value) { return value; } }

    static Object $r8$lambda$changed(Row row, Menu menu, boolean show, $ExternalSyntheticLambda8 done) {
      return done.invoke();
    }
    static void $r8$lambda$other(Row row, Menu menu, boolean show, $ExternalSyntheticLambda9 invalid) {}
    static void tryShowPopupMenu(Row row, Menu menu, boolean show, $ExternalSyntheticLambda8 done) {}
    static void $r8$lambda$wrong(View row, Menu menu, boolean show, $ExternalSyntheticLambda8 done) {}
  }

  static class Ambiguous {
    static class $ExternalSyntheticLambda0 { Object invoke() { return this; } }
    static void $r8$lambda$a(Row row, Ambiguous menu, boolean show, $ExternalSyntheticLambda0 done) {}
    static void $r8$lambda$b(Row row, Ambiguous menu, boolean show, $ExternalSyntheticLambda0 done) {}
  }

  @Test public void acceptsRenamedActionAndRenumberedCompletionOnly() throws Exception {
    Method action = ChannelPanel.popupAction(Menu.class, Row.class);
    assertEquals("$r8$lambda$changed", action.getName());
    Menu.$ExternalSyntheticLambda8 completion = new Menu.$ExternalSyntheticLambda8();
    assertSame(completion, action.invoke(null, null, new Menu(), true, completion));
  }

  @Test public void neverGuessesBetweenUnknownOrAmbiguousPopupActions() {
    assertThrows(NoSuchMethodException.class, () -> ChannelPanel.popupAction(Menu.class, Object.class));
    assertThrows(NoSuchMethodException.class, () -> ChannelPanel.popupAction(Ambiguous.class, Row.class));
  }

  static class Row extends View {
    boolean mShowingPublic, summary, stale;
    int entryReads;
    Row() { super(RuntimeEnvironment.getApplication()); }
    @Override public boolean isAttachedToWindow() { return true; }
    boolean isSummaryWithChildren() { return summary; }
    Object getEntry() {
      entryReads++;
      if (stale) throw new IllegalStateException("stale notification");
      return new Object() { final boolean mBlockable = false; };
    }
  }

  @Test public void protectedRowsAndDisabledFeatureRemainWithOos() throws Exception {
    try (var host = new TestSystemUiReceiver()) {
      ChannelPanel panel = host.runtime.channels;
      Row row = new Row();
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=disabled"));
      host.preferences.edit().putBoolean("channels", true).apply();
      KeyguardManager keyguard = row.getContext().getSystemService(KeyguardManager.class);
      Shadows.shadowOf(keyguard).setKeyguardLocked(true);
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=locked"));
      Shadows.shadowOf(keyguard).setKeyguardLocked(false);
      row.mShowingPublic = true;
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=redacted"));
      row.mShowingPublic = false;
      row.summary = true;
      assertFalse(panel.tryShow(row));
      assertTrue(panel.report().contains("last=summary"));
      assertEquals(0, row.entryReads);
    }
  }

  @Test public void aTransientFailureFallsBackWithoutSwitchingOffLaterPresses() throws Exception {
    Application app = RuntimeEnvironment.getApplication();
    SharedPreferences prefs = app.getSharedPreferences("test-channels", Context.MODE_PRIVATE);
    prefs.edit().putBoolean("channels", true).apply();
    ModuleEntry module = new ModuleEntry();
    module.attachFramework((XposedInterface) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.class}, (proxy, method, args) -> {
          assertEquals("log", method.getName());
          return null;
        }), () -> {});
    PanelRuntime runtime = new PanelRuntime(module, getClass().getClassLoader());
    Reflect.field(PanelRuntime.class, "app").set(runtime, app);
    Reflect.field(PanelRuntime.class, "prefs").set(runtime, prefs);
    Row row = new Row();
    row.stale = true;
    assertFalse(runtime.channels.tryShow(row));
    assertTrue(runtime.channels.report().contains("fallback IllegalStateException"));
    assertTrue(prefs.getBoolean("channels", false));
    row.stale = false;
    assertFalse(runtime.channels.tryShow(row));
    assertTrue(runtime.channels.report().contains("last=restricted"));
    assertEquals(2, row.entryReads);
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Intent;
import com.android.systemui.dagger.SysUIComponent;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = GraphOrderTest.Host.class)
public class GraphOrderTest {
  public static class Host extends Application {
    public SysUIComponent mSysUIComponent;
  }

  private final Host app = (Host)RuntimeEnvironment.getApplication();
  private final PanelRuntime runtime = new PanelRuntime(null, getClass().getClassLoader());

  private boolean available() throws Exception {
    return (Boolean)Reflect.method(PanelRuntime.class, "available", String.class).invoke(runtime, "bluetooth");
  }

  @Test public void firstComponentIsKeptAndReceiverIsRegisteredOnce() {
    app.mSysUIComponent = new SysUIComponent() {};
    runtime.attach(app);
    Object component = app.mSysUIComponent;
    int receivers = org.robolectric.Shadows.shadowOf(app).getRegisteredReceivers().size();
    app.mSysUIComponent = null;
    runtime.attach(app);
    assertSame(component, runtime.graph);
    assertEquals(receivers, org.robolectric.Shadows.shadowOf(app).getRegisteredReceivers().size());
  }

  @Test public void componentBetweenCallbacks() throws Exception {
    runtime.detailsHook = true;
    runtime.attach(app);
    assertFalse(available());
    app.mSysUIComponent = new SysUIComponent() {};
    runtime.attach(app);
    assertSame(app.mSysUIComponent, runtime.graph);
    assertTrue(available());
  }

  @Test public void earlyTapUsesSystemThenNextTapUsesPanel() throws Throwable {
    runtime.attach(app);
    var chain = (XposedInterface.Chain)Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> {
          assertEquals("proceed", method.getName());
          return "system";
        });
    assertEquals("system", runtime.redirect(chain, "bluetooth", null, () -> "native"));
    app.mSysUIComponent = new SysUIComponent() {};
    assertEquals("native", runtime.redirect(chain, "bluetooth", null, () -> "native"));
  }

  @Test public void statusCanRecoverEvenAfterBothCallbacks() {
    runtime.attach(app);
    runtime.attach(app);
    assertNull(runtime.graph);
    app.mSysUIComponent = new SysUIComponent() {};
    assertTrue(runtime.handleCommand(new Intent().putExtra("command", "status")).values().getBoolean("ready"));
  }
}

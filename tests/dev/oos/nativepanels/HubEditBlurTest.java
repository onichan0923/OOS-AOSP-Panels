package dev.oos.nativepanels;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class HubEditBlurTest {
  record State(Object current) {
    public Object getValue() { return current; }
  }

  static final class Hub {
    final Hub communalSceneInteractor = this, communalInteractor = this, communalViewModel = this;
    boolean idle = true, blur = true;
    Object edit;
    float radius = 48.5f;
    State isIdleOnCommunal() { return new State(idle); }
    State getEditModeState() { return new State(edit); }
    State isCommunalBlurring() { return new State(blur); }
    float getBlurRadiusPx() { return radius; }
  }

  static final class Returns {
    final List<Object> values = new ArrayList<>();
    final State count;
    Returns(int subscribers) { count = new State(subscribers); }
    public State getSubscriptionCount() { return count; }
    public boolean tryEmit(Object value) { return values.add(value); }
  }

  @Test public void editorTeardownUsesTheLiveHubRadiusOnlyWhenBackAndIdle() throws Exception {
    Hub hub = new Hub();
    Returns flow = new Returns(1);
    var target = new HubEditBlur.Target(Hub.class, Returns.class, flow);
    assertEquals("hidden", target.restore(null));
    hub.edit = "SHOWING";
    assertEquals("editing", target.restore(hub));
    hub.edit = null;
    hub.idle = false;
    assertEquals("away", target.restore(hub));
    hub.idle = true;
    hub.blur = false;
    assertEquals("disabled", target.restore(hub));
    hub.blur = true;
    hub.radius = Float.NaN;
    assertEquals("no-radius", target.restore(hub));
    hub.radius = 72.5f;
    assertEquals("sent", target.restore(hub));
    assertEquals(List.of(72.5f), flow.values);
  }

  @Test public void noEventForInactiveWindow() throws Exception {
    Returns flow = new Returns(0);
    var target = new HubEditBlur.Target(Hub.class, Returns.class, flow);
    assertEquals("inactive", target.restore(new Hub()));
    assertTrue(flow.values.isEmpty());
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class HubEditBlurTest {
  record State(Object current) {
    public Object getValue() { return current; }
  }

  enum Mode { SHOWING, CREATED }
  enum Destination { LOCKSCREEN, GLANCEABLE_HUB, GONE }
  enum Phase { RUNNING, FINISHED }
  record Step(Destination getTo, Phase getTransitionState) {}

  static final class Hub {
    final Hub keyguardTransitionInteractor = this;
    Step step = new Step(Destination.GLANCEABLE_HUB, Phase.FINISHED);
    State getTransitionState() { return new State(step); }
    void setEditModeState(Mode mode) { edit = mode; }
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

  @Test public void onlyTheCompletedEditorClearsShowingBeforeRelock() throws Exception {
    var target = new HubEditBlur.Target(Hub.class, Returns.class, new Returns(1));
    Hub hub = new Hub();
    hub.edit = Mode.CREATED;
    assertFalse(target.endEdit(hub));
    hub.edit = Mode.SHOWING;
    hub.idle = false;
    assertFalse(target.endEdit(hub));
    assertSame(Mode.SHOWING, hub.edit);
    hub.idle = true;
    assertTrue(target.endEdit(hub));
    assertNull(hub.edit);
    assertFalse(target.endEdit(hub));
  }

  @Test public void noBlurOnLockscreenEvenIfTheOldHubIsStillAttached() throws Exception {
    Hub hub = new Hub();
    Returns flow = new Returns(1);
    var target = new HubEditBlur.Target(Hub.class, Returns.class, flow);
    hub.step = new Step(Destination.GONE, Phase.FINISHED);
    assertEquals("transition", target.restore(hub));
    hub.step = new Step(Destination.GLANCEABLE_HUB, Phase.RUNNING);
    assertEquals("transition", target.restore(hub));
    hub.step = new Step(Destination.LOCKSCREEN, Phase.FINISHED);
    assertEquals("skip-LOCKSCREEN", target.restore(hub));
    assertTrue(flow.values.isEmpty());
  }

  @Test public void noEventForInactiveWindow() throws Exception {
    Returns flow = new Returns(0);
    var target = new HubEditBlur.Target(Hub.class, Returns.class, flow);
    assertEquals("inactive", target.restore(new Hub()));
    assertTrue(flow.values.isEmpty());
  }
}

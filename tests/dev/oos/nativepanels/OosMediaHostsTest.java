package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.widget.FrameLayout;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class OosMediaHostsTest {
  public interface Listener { Object invoke(boolean shown); }
  public static class Host {
    int location;
    boolean visible;
    Listener listener;
    FrameLayout view = new FrameLayout(RuntimeEnvironment.getApplication());
    Host(int location) { this.location = location; }
    public int getLocation() { return location; }
    public FrameLayout getHostView() { return view; }
    public boolean getVisible() { return visible; }
    public void addVisibilityChangeListener(Listener value) { listener = value; }
    public void removeVisibilityChangeListener(Listener value) { assertSame(listener, value); listener = null; }
  }
  public static class Model {
    public boolean usingMedia;
    Host quick = new Host(1), full = new Host(0);
    public Host getQqsMediaHost() { return quick; }
    public Host getQsMediaHost() { return full; }
  }

  private final Model model = new Model();
  private final FrameLayout frame = new FrameLayout(RuntimeEnvironment.getApplication());

  @Test public void initializedHostsUseOriginalFlowsAndKeepTheirParents() throws Exception {
    model.usingMedia = true;
    frame.addView(model.quick.view);
    var hosts = new OosMediaHosts(model, frame);
    hosts.observe(Listener.class, null, state -> fail());
    assertNull(model.quick.listener);
    assertNull(model.full.listener);
    hosts.close();
    assertSame(frame, model.quick.view.getParent());
    assertNull(model.full.view.getParent());
  }

  @Test public void missingFlowsFollowActiveAndResumableHostsUntilUnbound() throws Exception {
    model.full.visible = true;
    var hosts = new OosMediaHosts(model, frame);
    var values = new ArrayList<OosMediaHosts.Visibility>();
    hosts.observe(Listener.class, this, values::add);
    assertEquals(new OosMediaHosts.Visibility(false, true), values.get(0));
    Listener late = model.quick.listener;
    model.quick.visible = true;
    assertSame(this, late.invoke(true));
    assertEquals(new OosMediaHosts.Visibility(true, true), values.get(1));
    hosts.close();
    assertNull(model.full.listener);
    assertNull(model.quick.listener);
    late.invoke(false);
    assertEquals(2, values.size());
  }

  @Test public void rejectWrongLocationsUninitializedHostsAndViewsOwnedByAnotherShade() {
    model.full.location = 2;
    assertThrows(IllegalStateException.class, () -> new OosMediaHosts(model, frame));
    model.full.location = 0;
    FrameLayout other = new FrameLayout(frame.getContext());
    other.addView(model.quick.view);
    assertThrows(IllegalStateException.class, () -> new OosMediaHosts(model, frame));
    assertSame(other, model.quick.view.getParent());
    model.quick.view = model.full.view;
    assertThrows(IllegalStateException.class, () -> new OosMediaHosts(model, frame));
    model.quick.view = null;
    assertThrows(IllegalStateException.class, () -> new OosMediaHosts(model, frame));
  }
}

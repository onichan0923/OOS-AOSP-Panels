package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.KeyguardManager;
import android.view.View;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ChannelOverlayTest {
  enum State { NOTIFICATION, CUSTOM, UNLOCKED, LOCKSCREEN, IDLE, SHOWING }

  static class Row extends View {
    Object entry = new Object();
    Row() { super(RuntimeEnvironment.getApplication()); }
    Object getEntry() { return entry; }
  }

  static class Callback {
    int calls;
    boolean fail;
    boolean result = true;
    Object invoke() {
      calls++;
      if (fail) throw new IllegalStateException();
      return result;
    }
  }

  static class Session {
    final Row row;
    State track = State.NOTIFICATION, host = State.UNLOCKED;
    final Object click = new Object();
    final Callback reset = new Callback();
    Session(Row row) { this.row = row; }
    State getTrack() { return track; }
    State getHostHint() { return host; }
    View getOriginView() { return row; }
    Object getOnItemClick() { return click; }
    Callback getOnShown() { return reset; }
  }

  static class Ready {
    final Session session;
    final Callback canAttach = new Callback(), abandoned = new Callback();
    List<?> items = List.of("settings");
    Ready(Session session) { this.session = session; }
    View getOriginView() { return session.row; }
    Object getOnItemClick() { return session.click; }
    List<?> getItems() { return items; }
    Callback getCanAttach() { return canAttach; }
    Callback getOnAbandoned() { return abandoned; }
    Callback getOnShown() { throw new AssertionError("must not mark overlay as visible"); }
  }

  State phase = State.IDLE;
  State getPhase() { return phase; }
  private TestSystemUiReceiver host;
  private ChannelOverlay overlay;
  private Row row;
  private Session session;
  private Ready ready;

  @Before public void setup() throws Exception {
    host = new TestSystemUiReceiver();
    host.preferences.edit().putBoolean("channels", true).apply();
    overlay = new ChannelOverlay(host.runtime);
    row = new Row();
    session = new Session(row);
    ready = new Ready(session);
  }

  @After public void close() { host.close(); }

  private void submit(Session request, boolean longPress) throws Throwable {
    assertEquals(true, overlay.gesture(row, longPress, () -> overlay.request(request, () -> true)));
  }

  private void expectOriginal(Ready menu) throws Throwable {
    assertFalse(overlay.replace(this, menu, v -> { throw new AssertionError("unexpected editor"); }));
    assertEquals(0, menu.abandoned.calls);
    assertEquals(0, menu.session.reset.calls);
  }

  @Test public void asynchronousPressMatchesTheExactRequestOnlyOnce() throws Throwable {
    submit(session, true);
    expectOriginal(new Ready(new Session(row)));
    expectOriginal(new Ready(new Session(new Row())));
    assertTrue(overlay.replace(this, ready, v -> v == row));
    assertFalse(overlay.replace(this, ready, v -> true));
    assertEquals(1, ready.canAttach.calls);
    assertEquals(1, session.reset.calls);
    assertEquals(1, ready.abandoned.calls);
  }

  @Test public void synchronousPreparationAlsoEndsSessionWhenResetFails() throws Throwable {
    session.reset.fail = true;
    assertEquals(true, overlay.gesture(row, true, () ->
        overlay.request(session, () -> overlay.replace(this, ready, v -> true))));
    assertEquals(1, ready.abandoned.calls);
    assertEquals("cleanup-IllegalStateException", overlay.stage);
  }

  @Test public void laterLongPressSupersedesFirstEvenOnTheSameRow() throws Throwable {
    submit(session, true);
    Session next = new Session(row);
    submit(next, true);
    expectOriginal(ready);
    assertTrue(overlay.replace(this, new Ready(next), v -> v == row));
  }

  @Test public void busyRejectionPreservesEarlierAcceptedRequest() throws Throwable {
    submit(session, true);
    Session second = new Session(row);
    assertEquals(false, overlay.gesture(row, true, () -> overlay.request(second, () -> false)));
    expectOriginal(new Ready(second));
    assertTrue(overlay.replace(this, ready, v -> v == row));
  }

  @Test public void gearLockscreenCustomAndDisabledMenusAreUntouched() throws Throwable {
    submit(session, false);
    expectOriginal(ready);
    session.host = State.LOCKSCREEN;
    submit(session, true);
    expectOriginal(ready);
    session.host = State.UNLOCKED;
    session.track = State.CUSTOM;
    submit(session, true);
    expectOriginal(ready);
    session.track = State.NOTIFICATION;
    host.preferences.edit().putBoolean("channels", false).apply();
    submit(session, true);
    expectOriginal(ready);
  }

  @Test public void rejectionOrExceptionDoesNotLeakGestureToAnotherRequest() throws Throwable {
    assertEquals(false, overlay.gesture(row, true, () -> overlay.request(session, () -> false)));
    expectOriginal(ready);
    assertThrows(IllegalStateException.class, () -> overlay.gesture(row, true, () ->
        overlay.request(session, () -> { throw new IllegalStateException(); })));
    overlay.request(session, () -> true);
    expectOriginal(ready);
  }

  @Test public void recycledRowBusyOverlayEmptyItemsAndDeniedAttachmentStayWithOos() throws Throwable {
    submit(session, true);
    row.entry = new Object();
    expectOriginal(ready);
    phase = State.SHOWING;
    submit(session, true);
    expectOriginal(ready);
    phase = State.IDLE;
    ready.items = List.of();
    submit(session, true);
    expectOriginal(ready);
    assertEquals(0, ready.canAttach.calls);
    ready.items = List.of("settings");
    ready.canAttach.result = false;
    submit(session, true);
    expectOriginal(ready);
    assertEquals(1, ready.canAttach.calls);
  }

  @Test public void lockOrDisableDuringPreparationPreservesOriginalMenu() throws Throwable {
    submit(session, true);
    KeyguardManager keyguard = row.getContext().getSystemService(KeyguardManager.class);
    Shadows.shadowOf(keyguard).setKeyguardLocked(true);
    assertFalse(overlay.replace(this, ready, host.runtime.channels::tryShow));
    assertTrue(host.runtime.channels.report().contains("last=locked"));
    Shadows.shadowOf(keyguard).setKeyguardLocked(false);
    submit(session, true);
    host.preferences.edit().putBoolean("channels", false).apply();
    assertFalse(overlay.replace(this, ready, host.runtime.channels::tryShow));
    assertTrue(host.runtime.channels.report().contains("last=disabled"));
    assertEquals(0, session.reset.calls);
    assertEquals(0, ready.abandoned.calls);
  }

  @Test public void failedEditorDoesNotCancelOosOrPreventRetry() throws Throwable {
    submit(session, true);
    assertFalse(overlay.replace(this, ready, v -> false));
    assertEquals(0, ready.abandoned.calls);
    assertEquals(0, session.reset.calls);
    submit(session, true);
    assertTrue(overlay.replace(this, ready, v -> true));
  }
}

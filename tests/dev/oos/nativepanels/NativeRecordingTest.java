package dev.oos.nativepanels;

import static org.junit.Assert.*;
import org.junit.Test;

public class NativeRecordingTest {
  @Test public void timerFlowIsNotUnderTheSharedChipUiPackage() {
    assertEquals("com.android.systemui.statusbar.chips.screenrecord.ui.viewmodel."
        + "ScreenRecordChipViewModel$special$$inlined$map$2$2", RecordingUi.TIMER_FLOW);
  }

  @Test public void genericProjectionUsesCardOwnerAndConflictingHostsNeverMerge() {
    String app = Protocol.TARGET;
    assertEquals(app, RecordingUi.alertOwner(app, null));
    assertEquals(app, RecordingUi.alertOwner(app, ""));
    assertEquals(app, RecordingUi.alertOwner(null, app));
    assertEquals(app, RecordingUi.alertOwner(app, app));
    assertNull(RecordingUi.alertOwner(null, null));
    assertNull(RecordingUi.alertOwner(app, "other"));
    assertNull(RecordingUi.alertOwner("other", app));
  }

  @Test public void theFirstTimerCanBeStyledBeforeProjectionOwnershipIsKnown() {
    for (String pending : new String[]{null, ""}) {
      assertTrue(RecordingUi.canStyleTimer(pending));
      assertFalse(RecordingUi.sameRecording("ScreenRecord", pending, "ShareToApp", Protocol.TARGET, true));
    }
    assertTrue(RecordingUi.canStyleTimer(Protocol.TARGET));
    assertFalse(RecordingUi.canStyleTimer("other"));
  }

  @Test public void onlyMergeTheSystemUiProjectionWithAControllableRecording() {
    String app = Protocol.TARGET;
    assertTrue(RecordingUi.sameRecording("ScreenRecord", app, "ShareToApp", app, true));
    assertFalse(RecordingUi.sameRecording("ScreenRecord", app, "ShareToApp", app, false));
    assertFalse(RecordingUi.sameRecording("ScreenRecord", app, "CastToOtherDevice", app, true));
    assertFalse(RecordingUi.sameRecording("ScreenRecord", app, "ShareToApp", "other", true));
    assertFalse(RecordingUi.sameRecording("ScreenRecord", null, "ShareToApp", app, true));
    assertFalse(RecordingUi.sameRecording("Other", app, "ShareToApp", app, true));
  }

  @Test public void replaceOnlyTheSystemRecorderSavedMask() {
    String channel = "screen_record", group = "screen_record_saved";
    assertTrue(RecordingUi.saved(channel, group, Protocol.TARGET, 14, 14, 24));
    assertFalse(RecordingUi.saved(channel, null, Protocol.TARGET, 14, 14, 24));
    assertFalse(RecordingUi.saved("live_alert", group, Protocol.TARGET, 14, 14, 24));
    assertFalse(RecordingUi.saved(channel, group, "other", 14, 14, 24));
    assertFalse(RecordingUi.saved(channel, group, Protocol.TARGET, 24, 14, 24));
    assertFalse(RecordingUi.saved(channel, group, Protocol.TARGET, 14, 14, 0));
  }

  static final class Controller {
    boolean starting, recording, cancelled;
    int stopReason;
    public boolean isStarting() { return starting; }
    public boolean isRecording() { return recording; }
    public void cancelCountdown$1() { cancelled = true; }
    public void stopRecording(int reason) { stopReason = reason; }
    public Controller getStatus() { return this; }
    public Object getValue() { return new Object(); }
  }

  @Test public void countdownCancelAndRecordingStopFollowThePlatformTile() throws Throwable {
    Controller c = new Controller();
    assertEquals(NativeRecording.State.IDLE, NativeRecording.state(c, false));
    NativeRecording.stop(c, NativeRecording.State.IDLE, false);
    assertEquals(0, c.stopReason);
    c.starting = true;
    NativeRecording.stop(c, NativeRecording.state(c, false), false);
    assertTrue(c.cancelled);
    assertEquals(0, c.stopReason);
    c.starting = false;
    c.recording = true;
    NativeRecording.stop(c, NativeRecording.state(c, false), false);
    assertEquals(5, c.stopReason);
    c.stopReason = 0;
    NativeRecording.stop(c, NativeRecording.State.STARTING, true);
    assertEquals(5, c.stopReason);
  }

  @Test public void unknownToolbarStateIsNotTreatedAsAnIdleOrActiveSession() {
    assertThrows(IllegalStateException.class, () -> NativeRecording.state(new Controller(), true));
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;
import org.junit.Test;

public class NativeRecordingTest {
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

package dev.oos.nativepanels;

import static org.junit.Assert.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.EnumSet;
import java.util.Set;
import dev.oos.nativepanels.RootRestart.Host;
import org.junit.Test;

public class RootRestartTest {
  @Test public void manualBatchUsesOneShellAndReportsOnlyCompletedProcesses() throws Exception {
    FakeShell shell = new FakeShell("0", "FAILED");
    shell.progress = new String[]{"OOSNP_SENT=com.android.systemui", "OOSNP_IDLE=com.oplus.screenshot"};
    var report = RootRestart.runBatch(shell, 1000, 1000, EnumSet.of(Host.UI, Host.SCREENSHOT, Host.SETTINGS));
    assertEquals(RootRestart.Result.FAILED, report.result());
    assertEquals(Set.of(Host.UI, Host.SCREENSHOT), report.applied());
    assertEquals(Set.of(Host.UI), report.restarted());
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.commands().contains("in com.android.systemui com.oplus.screenshot com.android.settings; do"));
    assertFalse(shell.commands().contains("reboot"));
    assertFalse(shell.commands().contains("system_server"));
    assertFalse(shell.commands().contains("force-stop"));
    assertFalse(shell.commands().contains("com.oplus.nas"));
  }

  @Test public void updateCardKeepsItsSingleSystemUiCommandAndStatus() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    var report = RootRestart.runBatch(shell, 1000, 1000, Set.of(Host.UI));
    assertEquals(RootRestart.Result.REQUESTED, report.result());
    assertEquals(Set.of(Host.UI), report.restarted());
    assertTrue(shell.commands().contains("/system/bin/killall -TERM com.android.systemui"));
    assertFalse(shell.commands().contains("for oosnp_target"));
  }

  @Test public void deniedBatchNeverSendsAnyProcessNames() throws Exception {
    FakeShell shell = new FakeShell("2000", "OK");
    var report = RootRestart.runBatch(shell, 1000, 1000, EnumSet.allOf(Host.class));
    assertEquals(RootRestart.Result.DENIED, report.result());
    assertTrue(report.applied().isEmpty());
    assertEquals(0, shell.restartRequests);
    for (Host host : Host.values()) assertFalse(shell.commands().contains(host.process));
  }

  @Test public void screenshotOnlyDoesNotRestartTheSystemUiOrAnyOtherHost() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    shell.progress = new String[]{"OOSNP_SENT=com.oplus.screenshot"};
    var report = RootRestart.runBatch(shell, 1000, 1000, Set.of(Host.SCREENSHOT));
    assertEquals(Set.of(Host.SCREENSHOT), report.restarted());
    for (Host host : Host.values())
      assertEquals(host == Host.SCREENSHOT, shell.commands().contains(host.process));
  }

  @Test
  public void sendsRestartOnlyAfterRootHandshake() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    assertEquals(RootRestart.Result.REQUESTED, RootRestart.run(shell, 1000, 1000));
    assertTrue(shell.commands().contains("/system/bin/killall -TERM com.android.systemui"));
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void denialDoesNotQueueDestructiveCommand() throws Exception {
    FakeShell shell = new FakeShell("2000", "OK");
    assertEquals(RootRestart.Result.DENIED, RootRestart.run(shell, 1000, 1000));
    assertFalse(shell.commands().contains("killall"));
    assertEquals(0, shell.restartRequests);
  }

  @Test
  public void timedOutAuthorizationCannotRunRestartLater() throws Exception {
    FakeShell shell = new FakeShell(null, "OK");
    assertEquals(RootRestart.Result.TIMEOUT, RootRestart.run(shell, 25, 1000));
    assertFalse(shell.commands().contains("killall"));
    assertTrue(shell.destroyed);
  }

  @Test
  public void missingSystemUiIsReportedWithoutRetry() throws Exception {
    FakeShell shell = new FakeShell("0", "NOT_RUNNING");
    assertEquals(RootRestart.Result.NOT_RUNNING, RootRestart.run(shell, 1000, 1000));
    assertEquals(1, shell.restartRequests);
  }

  @Test
  public void permissionRestartTargetsOnlyTheGoogleControllerWithoutForceStoppingIt() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    assertEquals(RootRestart.Result.REQUESTED,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 1000, 1000, () -> true));
    String command = shell.commands();
    assertTrue(command.contains("/system/bin/pidof com.google.android.permissioncontroller"));
    assertTrue(command.contains("/system/bin/killall -TERM com.google.android.permissioncontroller"));
    assertFalse(command.contains("com.android.systemui"));
    assertFalse(command.contains("com.android.permissioncontroller"));
    assertFalse(command.contains("force-stop"));
    assertFalse(command.contains("reboot"));
    assertFalse(command.contains("pm grant"));
    assertFalse(command.contains("pm revoke"));
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void androidPermissionRestartOnlyTargetsTheSelectedController() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    assertEquals(RootRestart.Result.REQUESTED,
        RootRestart.runPermissionController(PermissionControllerHost.ANDROID, shell, 1000, 1000, () -> true));
    String command = shell.commands();
    assertTrue(command.contains("/system/bin/pidof com.android.permissioncontroller"));
    assertTrue(command.contains("/system/bin/killall -TERM com.android.permissioncontroller"));
    assertFalse(command.contains("com.google.android.permissioncontroller"));
    assertFalse(command.contains("com.oplus.securitypermission"));
    assertEquals(1, shell.restartRequests);
  }

  @Test
  public void permissionRestartDenialDoesNotSendAnyTargetCommand() throws Exception {
    FakeShell shell = new FakeShell("2000", "OK");
    assertEquals(RootRestart.Result.DENIED,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 1000, 1000, () -> true));
    assertFalse(shell.commands().contains("permissioncontroller"));
    assertFalse(shell.commands().contains("killall"));
    assertEquals(0, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void permissionRestartAuthorizationTimeoutCannotQueueALaterRestart() throws Exception {
    FakeShell shell = new FakeShell(null, "OK");
    assertEquals(RootRestart.Result.TIMEOUT,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 25, 1000, () -> true));
    assertFalse(shell.commands().contains("permissioncontroller"));
    assertFalse(shell.commands().contains("killall"));
    assertEquals(0, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void permissionRestartRechecksCancellationAfterRootApproval() throws Exception {
    AtomicBoolean allowed = new AtomicBoolean(true);
    FakeShell shell = new FakeShell("0", "OK");
    shell.beforeAuthorizationReply = () -> allowed.set(false);
    assertEquals(RootRestart.Result.FAILED,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 1000, 1000, allowed::get));
    assertTrue(shell.probed);
    assertFalse(shell.commands().contains("permissioncontroller"));
    assertFalse(shell.commands().contains("killall"));
    assertEquals(0, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void alreadyCancelledPermissionRestartDoesNotEvenSendTheRootProbe() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    assertEquals(RootRestart.Result.FAILED,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 1000, 1000, () -> false));
    assertEquals("", shell.commands());
    assertFalse(shell.probed);
    assertEquals(0, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void permissionRestartCommandTimeoutEndsTheShellWithoutRetry() throws Exception {
    FakeShell shell = new FakeShell("0", null);
    assertEquals(RootRestart.Result.TIMEOUT,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 1000, 25, () -> true));
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void permissionControllerAlreadyStoppedIsReportedWithoutRetry() throws Exception {
    FakeShell shell = new FakeShell("0", "NOT_RUNNING");
    assertEquals(RootRestart.Result.NOT_RUNNING,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 1000, 1000, () -> true));
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void failedPermissionRestartDoesNotReportSuccessOrRetry() throws Exception {
    FakeShell shell = new FakeShell("0", "FAILED");
    assertEquals(RootRestart.Result.FAILED,
        RootRestart.runPermissionController(PermissionControllerHost.GOOGLE, shell, 1000, 1000, () -> true));
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void bluetoothSettingsRestartTargetsOnlyTheTwoSettingsHosts() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    assertEquals(RootRestart.Result.REQUESTED,
        RootRestart.runBluetoothSettings(shell, 1000, 1000, () -> true));
    String command = shell.commands();
    assertTrue(command.contains("for oosnp_target in com.android.settings com.oplus.wirelesssettings; do"));
    assertTrue(command.contains("/system/bin/pidof \"$oosnp_target\""));
    assertTrue(command.contains("/system/bin/killall -TERM \"$oosnp_target\""));
    assertFalse(command.contains("com.android.bluetooth"));
    assertFalse(command.contains("com.android.systemui"));
    assertFalse(command.contains("permissioncontroller"));
    assertFalse(command.contains("force-stop"));
    assertFalse(command.contains("reboot"));
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void bluetoothSettingsRestartDenialNeverSendsTheProcessList() throws Exception {
    FakeShell shell = new FakeShell("2000", "OK");
    assertEquals(RootRestart.Result.DENIED,
        RootRestart.runBluetoothSettings(shell, 1000, 1000, () -> true));
    assertFalse(shell.commands().contains("com.android.settings"));
    assertFalse(shell.commands().contains("killall"));
    assertEquals(0, shell.restartRequests);
  }

  @Test
  public void bluetoothSettingsRestartCancelledDuringRootApprovalCannotRunLater() throws Exception {
    AtomicBoolean allowed = new AtomicBoolean(true);
    FakeShell shell = new FakeShell("0", "OK");
    shell.beforeAuthorizationReply = () -> allowed.set(false);
    assertEquals(RootRestart.Result.FAILED,
        RootRestart.runBluetoothSettings(shell, 1000, 1000, allowed::get));
    assertTrue(shell.probed);
    assertFalse(shell.commands().contains("com.android.settings"));
    assertFalse(shell.commands().contains("killall"));
    assertEquals(0, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test
  public void bluetoothSettingsAlreadyStoppedDoesNotCauseASecondAttempt() throws Exception {
    FakeShell shell = new FakeShell("0", "NOT_RUNNING");
    assertEquals(RootRestart.Result.NOT_RUNNING,
        RootRestart.runBluetoothSettings(shell, 1000, 1000, () -> true));
    assertEquals(1, shell.restartRequests);
    assertTrue(shell.destroyed);
  }

  @Test public void launcherRestartTargetsOnlyTheLauncherAfterRootApproval() throws Exception {
    FakeShell shell = new FakeShell("0", "OK");
    assertEquals(RootRestart.Result.REQUESTED, RootRestart.runLauncher(shell, 1000, 1000, () -> true));
    assertTrue(shell.commands().contains("/system/bin/killall -TERM com.android.launcher;"));
    assertFalse(shell.commands().contains("com.android.systemui"));
    assertEquals(1, shell.restartRequests);
    FakeShell denied = new FakeShell("2000", "OK");
    assertEquals(RootRestart.Result.DENIED, RootRestart.runLauncher(denied, 1000, 1000, () -> true));
    assertEquals(0, denied.restartRequests);
  }

  /** Simulates root-manager I/O. Never launches su or evaluates the shell payload. */
  private static final class FakeShell extends Process {
    final PipedInputStream input = new PipedInputStream();
    final PipedOutputStream replies = new PipedOutputStream(input);
    final ByteArrayOutputStream received = new ByteArrayOutputStream();
    final String uid, result;
    boolean probed, destroyed;
    int restartRequests;
    String[] progress = {};
    Runnable beforeAuthorizationReply = () -> {};
    final OutputStream output =
        new OutputStream() {
          @Override
          public void write(int b) {
            received.write(b);
          }

          @Override
          public void flush() throws IOException {
            if (!probed && commands().contains("OOSNP_UID=")) {
              probed = true;
              beforeAuthorizationReply.run();
              if (uid != null) reply("OOSNP_UID=" + uid);
            } else if (commands().contains("killall") && restartRequests == 0) {
              restartRequests++;
              for (String line : progress) reply(line);
              if (result != null) reply("OOSNP_RESTART=" + result);
            }
          }
        };

    FakeShell(String uid, String result) throws IOException {
      this.uid = uid;
      this.result = result;
    }

    String commands() {
      return new String(received.toByteArray(), StandardCharsets.UTF_8);
    }

    void reply(String text) throws IOException {
      replies.write((text + "\n").getBytes(StandardCharsets.UTF_8));
      replies.flush();
    }

    @Override
    public OutputStream getOutputStream() {
      return output;
    }

    @Override
    public InputStream getInputStream() {
      return input;
    }

    @Override
    public InputStream getErrorStream() {
      return new ByteArrayInputStream(new byte[0]);
    }

    @Override
    public int waitFor() {
      return 0;
    }

    @Override
    public int exitValue() {
      return 0;
    }

    @Override
    public boolean isAlive() {
      return !destroyed;
    }

    @Override
    public void destroy() {
      destroyed = true;
      try {
        replies.close();
      } catch (IOException ignored) {
      }
    }

    @Override
    public Process destroyForcibly() {
      destroy();
      return this;
    }
  }
}

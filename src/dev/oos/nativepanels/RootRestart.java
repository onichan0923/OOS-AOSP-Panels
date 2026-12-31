package dev.oos.nativepanels;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A one-shot interactive root shell; no destructive command is sent until UID 0 is confirmed. */
final class RootRestart {
  enum Result {
    REQUESTED,
    DENIED,
    TIMEOUT,
    NOT_RUNNING,
    FAILED
  }

  private static final String PROBE = "printf '\\nOOSNP_UID=%s\\n' \"$(/system/bin/id -u)\"\n";
  // Only compiled process names may reach the shell. There is deliberately no
  // system_server target: that scope requires a full device restart.
  enum Host {
    UI(Protocol.TARGET),
    LAUNCHER(LauncherIconRefresh.PACKAGE),
    SCREENSHOT(ScreenshotPreview.PACKAGE),
    SHARE(ShareSheetHook.PACKAGE),
    SETTINGS(BluetoothDetailsSettings.SETTINGS_PACKAGE),
    WIRELESS(BluetoothDetailsSettings.WIRELESS_PACKAGE),
    GOOGLE_PERMISSION(PermissionControllerHost.GOOGLE.packageName),
    ANDROID_PERMISSION(PermissionControllerHost.ANDROID.packageName),
    NETWORK(VpnSuggestionHook.PACKAGE);

    final String process;
    Host(String process) { this.process = process; }
  }

  record Report(Result result, Set<Host> applied, Set<Host> restarted) {}

  private static String batchCommand(Set<Host> hosts) {
    StringBuilder names = new StringBuilder();
    for (Host host : hosts) names.append(' ').append(host.process);
    return "oosnp_running=0\n"
        + "oosnp_failed=0\n"
        + "for oosnp_target in" + names + "; do\n"
        + "  if ! /system/bin/pidof \"$oosnp_target\" >/dev/null; then\n"
        + "    echo OOSNP_IDLE=\"$oosnp_target\"\n"
        + "  elif /system/bin/killall -TERM \"$oosnp_target\"; then\n"
        + "    oosnp_running=1\n"
        + "    echo OOSNP_SENT=\"$oosnp_target\"\n"
        + "  else\n"
        + "    oosnp_failed=1\n"
        + "  fi\n"
        + "done\n"
        + "if [ \"$oosnp_failed\" = 1 ]; then\n"
        + "  echo OOSNP_RESTART=FAILED\n"
        + "  exit 12\n"
        + "fi\n"
        + "if [ \"$oosnp_running\" = 0 ]; then\n"
        + "  echo OOSNP_RESTART=NOT_RUNNING\n"
        + "  exit 11\n"
        + "fi\n"
        + "echo OOSNP_RESTART=OK\n"
        + "exit 0\n";
  }

  private static String singleHostCommand(String processName) {
    return "if ! /system/bin/pidof " + processName + " >/dev/null; then\n"
          + "  echo OOSNP_RESTART=NOT_RUNNING\n"
          + "  exit 11\n"
          + "fi\n"
          + "if /system/bin/killall -TERM " + processName + "; then\n"
          + "  echo OOSNP_RESTART=OK\n"
          + "  exit 0\n"
          + "fi\n"
          + "echo OOSNP_RESTART=FAILED\n"
          + "exit 12\n";
  }

  private RootRestart() {}

  static Report restart(Set<Host> hosts) throws IOException {
    if (hosts.isEmpty()) throw new IllegalArgumentException("No process selected");
    return runBatch(new ProcessBuilder("su").redirectErrorStream(true).start(), 60_000, 10_000, hosts);
  }

  static Report runBatch(Process process, long authTimeoutMs, long commandTimeoutMs, Set<Host> hosts) {
    // Keep the original System UI-only command and outcome for the update card.
    if (hosts.equals(Set.of(Host.UI))) {
      Result result = run(process, authTimeoutMs, commandTimeoutMs);
      Set<Host> sent = result == Result.REQUESTED ? Set.of(Host.UI) : Set.of();
      return new Report(result, sent, sent);
    }
    var applied = EnumSet.noneOf(Host.class);
    var restarted = EnumSet.noneOf(Host.class);
    Result result = run(process, authTimeoutMs, commandTimeoutMs, batchCommand(hosts), () -> true, line -> {
      for (Host host : hosts) {
        if (line.equals("OOSNP_SENT=" + host.process)) {
          applied.add(host);
          restarted.add(host);
        } else if (line.equals("OOSNP_IDLE=" + host.process)) applied.add(host);
      }
    });
    // Only a terminal marker completes the report. Timeouts have no reliable outcome.
    if (result == Result.TIMEOUT || result == Result.DENIED)
      return new Report(result, Set.of(), Set.of());
    return new Report(result, Set.copyOf(applied), Set.copyOf(restarted));
  }

  /** Ends the controller's main process; Android starts it for the next permission request. */
  static Result restartPermissionController(PermissionControllerHost host, BooleanSupplier allowed) throws IOException {
    if (!allowed.getAsBoolean()) return Result.FAILED;
    return runPermissionController(host,
        new ProcessBuilder("su").redirectErrorStream(true).start(), 60_000, 10_000, allowed);
  }

  /** Reloads only the two Settings hosts; the Bluetooth service and connections keep running. */
  static Result restartBluetoothSettings(BooleanSupplier allowed) throws IOException {
    if (!allowed.getAsBoolean()) return Result.FAILED;
    return runBluetoothSettings(
        new ProcessBuilder("su").redirectErrorStream(true).start(), 60_000, 10_000, allowed);
  }

  static Result runBluetoothSettings(Process process, long authTimeoutMs,
      long commandTimeoutMs, BooleanSupplier allowed) {
    return run(process, authTimeoutMs, commandTimeoutMs,
        batchCommand(EnumSet.of(Host.SETTINGS, Host.WIRELESS)), allowed);
  }

  static Result restartSettings(BooleanSupplier allowed) throws IOException {
    if (!allowed.getAsBoolean()) return Result.FAILED;
    return run(new ProcessBuilder("su").redirectErrorStream(true).start(), 60_000, 10_000,
        singleHostCommand(BluetoothDetailsSettings.SETTINGS_PACKAGE), allowed);
  }

  static Result restartShareSheet(BooleanSupplier allowed) throws IOException {
    if (!allowed.getAsBoolean()) return Result.FAILED;
    return run(new ProcessBuilder("su").redirectErrorStream(true).start(), 60_000, 10_000,
        singleHostCommand(ShareSheetHook.PACKAGE), allowed);
  }

  static Result restartScreenshot(BooleanSupplier allowed) throws IOException {
    if (!allowed.getAsBoolean()) return Result.FAILED;
    return run(new ProcessBuilder("su").redirectErrorStream(true).start(), 60_000, 10_000,
        singleHostCommand(ScreenshotPreview.PACKAGE), allowed);
  }

  static Result restartLauncher(BooleanSupplier allowed) throws IOException {
    if (!allowed.getAsBoolean()) return Result.FAILED;
    return runLauncher(new ProcessBuilder("su").redirectErrorStream(true).start(), 60_000, 10_000, allowed);
  }

  static Result runLauncher(Process process, long authTimeoutMs, long commandTimeoutMs, BooleanSupplier allowed) {
    return run(process, authTimeoutMs, commandTimeoutMs, singleHostCommand(LauncherIconRefresh.PACKAGE), allowed);
  }

  static Result run(Process process, long authTimeoutMs, long commandTimeoutMs) {
    return run(process, authTimeoutMs, commandTimeoutMs, singleHostCommand(Protocol.TARGET), () -> true);
  }

  static Result runPermissionController(PermissionControllerHost host, Process process, long authTimeoutMs,
      long commandTimeoutMs, BooleanSupplier allowed) {
    return run(process, authTimeoutMs, commandTimeoutMs, singleHostCommand(host.packageName), allowed);
  }

  private static Result run(Process process, long authTimeoutMs, long commandTimeoutMs,
      String command, BooleanSupplier allowed) {
    return run(process, authTimeoutMs, commandTimeoutMs, command, allowed, ignored -> {});
  }

  private static Result run(Process process, long authTimeoutMs, long commandTimeoutMs,
      String command, BooleanSupplier allowed, Consumer<String> progress) {
    CompletableFuture<String> uid = new CompletableFuture<>();
    CompletableFuture<String> outcome = new CompletableFuture<>();
    Thread reader =
        new Thread(
            () -> {
              try (BufferedReader in =
                  new BufferedReader(
                      new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = in.readLine()) != null) {
                  if (line.startsWith("OOSNP_UID=")) uid.complete(line.substring(10).trim());
                  else if (line.startsWith("OOSNP_RESTART="))
                    outcome.complete(line.substring(14).trim());
                  else if (!outcome.isDone() && uid.isDone()) progress.accept(line);
                }
              } catch (IOException ignored) {
              } finally {
                uid.complete("");
                outcome.complete("FAILED");
              }
            },
            "RootRestart-output");
    reader.setDaemon(true);
    reader.start();
    try (Writer out = new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8)) {
      if (!allowed.getAsBoolean()) return Result.FAILED;
      out.write(PROBE);
      out.flush();
      if (!"0".equals(uid.get(authTimeoutMs, TimeUnit.MILLISECONDS))) return Result.DENIED;
      // The user may turn the feature off while the root manager is asking for approval.
      if (!allowed.getAsBoolean()) return Result.FAILED;
      out.write(command);
      out.flush();
      String status = outcome.get(commandTimeoutMs, TimeUnit.MILLISECONDS);
      if ("OK".equals(status)) return Result.REQUESTED;
      if ("NOT_RUNNING".equals(status)) return Result.NOT_RUNNING;
      return Result.FAILED;
    } catch (TimeoutException e) {
      return Result.TIMEOUT;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return Result.FAILED;
    } catch (IOException | ExecutionException e) {
      return Result.FAILED;
    } finally {
      process.destroy();
      if (process.isAlive()) process.destroyForcibly();
      reader.interrupt();
    }
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.ActivityManager.RunningTaskInfo;
import android.graphics.Rect;
import android.os.Binder;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.view.SurfaceControl.Transaction;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Minimal Shell contracts for the two asynchronous halves of ConvertToBubble. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class BubbleConversionTest {
  static final class Task extends RunningTaskInfo {
    final Object token;
    Task(Object token) { this.token = token; }
  }

  static final class Info {
    record Change(Task task, SurfaceControl leash, SurfaceControl image) {
      Task getTaskInfo() { return task; }
      int getMode() { return 6; }
      SurfaceControl getLeash() { return leash; }
      SurfaceControl getSnapshot() { return image; }
      Rect getStartAbsBounds() { return new Rect(10, 20, 100, 200); }
    }
    final Change change;
    Info(Change change) { this.change = change; }
    List<Change> getChanges() { return List.of(change); }
  }

  static final class Tx extends Transaction {
    int applied, scales, crops;
    SurfaceControl reset;
    @Override public Transaction setScale(SurfaceControl surface, float x, float y) {
      assertEquals(1f, x, 0f);
      assertEquals(1f, y, 0f);
      reset = surface;
      scales++;
      return this;
    }
    @Override public Transaction setCrop(SurfaceControl surface, Rect crop) {
      assertSame(reset, surface);
      assertNull(crop);
      crops++;
      return this;
    }
    @Override public void apply() { applied++; }
  }

  static final class Shell {
    final Shell mBubbleData = this, mTaskViewTransitions = this, mBubbleHelper = this;
    int entries, externalDone;
    boolean owned = true;
    boolean isAppBubbleTask(RunningTaskInfo info) { return owned; }
    void notificationEntryUpdated(Object item, boolean suppressFlyout, boolean showInShade) { entries++; }
    void onExternalDone(IBinder transition) { externalDone++; }
    void convert(RunningTaskInfo info, Object drag) {}
  }

  static final class Conversion {
    final Shell this$0 = new Shell();
    final Object mBubble = new Object(), mExpandedViewAnimator = new Object();
    final Conversion mTransitionProgress = this;
    final Rect mStartBounds = new Rect();
    Task mTaskInfo = new Task(new Object());
    IBinder mTransition = new Binder();
    Transaction mFinishT;
    Object mFinishCb, mFinishWct;
    SurfaceControl mTaskLeash;
    int ready, expanded, cleanups;
    void cleanup() { cleanups++; mFinishCb = null; }
    void startExpandAnim() { expanded++; }
    void setTransitionReady() { ready++; }
    void playAnimation(boolean animate) {}
    boolean startAnimation(IBinder token, Info info, Transaction start, Transaction end, Object finish) { return true; }
  }

  private final Conversion owner = new Conversion();
  private final Shell shell = owner.this$0;
  private final Tx start = new Tx(), finish = new Tx();
  private final SurfaceControl surface = new SurfaceControl.Builder().setName("task").build();
  private int stockStarts, plays;

  private XposedInterface.Chain chain(Object... args) {
    return (XposedInterface.Chain)Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, call) -> switch (method.getName()) {
          case "getThisObject" -> owner;
          case "getArg" -> args[(int)call[0]];
          case "proceed" -> {
            if (args.length == 5) { stockStarts++; yield true; }
            assertArrayEquals(new Object[]{false}, (Object[])call[0]);
            plays++;
            owner.cleanup();
            yield null;
          }
          default -> throw new AssertionError(method);
        });
  }

  private BubbleConversion submit(boolean floating) throws Exception {
    var guard = new BubbleConversion(Conversion.class);
    guard.submit(Reflect.method(Shell.class, "convert", RunningTaskInfo.class, Object.class), shell, owner.mTaskInfo, null, floating);
    return guard;
  }

  private XposedInterface.Chain request(SurfaceControl leash, SurfaceControl snapshot) {
    var change = new Info.Change(new Task(owner.mTaskInfo.token), leash, snapshot);
    return chain(owner.mTransition, new Info(change), start, finish, new Object());
  }

  @Test public void missingSnapshotUsesTheTaskAndFinishesOnceEvenWithLateSurfaceCallback() throws Throwable {
    var guard = submit(false);
    assertTrue(surface.isValid());
    assertEquals(true, guard.start(request(surface, null)));
    assertEquals(0, stockStarts);
    assertSame(surface, owner.mTaskLeash);
    assertSame(finish, owner.mFinishT);
    assertEquals(1, shell.entries);
    assertEquals(1, start.applied);
    assertSame(surface, start.reset);
    assertSame(surface, finish.reset);
    assertEquals(1, shell.externalDone);
    assertNull(owner.mTransition);
    assertEquals(1, owner.ready);
    assertEquals(1, owner.expanded);
    assertEquals(0, plays);
    guard.play(chain(true));
    guard.play(chain(true));
    assertEquals(1, plays);
    assertEquals(1, owner.cleanups);
    assertEquals("direct", guard.report());
  }

  @Test public void validSnapshotOrUnrelatedConversionKeepsShellAnimation() throws Throwable {
    var guard = new BubbleConversion(Conversion.class);
    guard.start(request(surface, null));
    guard = submit(false);
    guard.start(request(surface, surface));
    assertEquals(2, stockStarts);
    assertEquals(0, shell.entries);
    assertEquals(0, owner.cleanups);
    assertEquals(0, start.applied);
    assertEquals(0, start.scales + finish.scales);
  }

  @Test public void floatingSnapshotResetsOnlyTheTaskInBothShellTransactions() throws Throwable {
    var image = new SurfaceControl.Builder().setName("snapshot").build();
    var guard = submit(true);
    assertEquals(true, guard.start(request(surface, image)));
    assertEquals(1, stockStarts);
    assertEquals("snapshot-reset", guard.report());
    for (Tx tx : List.of(start, finish)) {
      assertEquals(1, tx.scales);
      assertEquals(1, tx.crops);
      assertSame(surface, tx.reset);
      assertEquals(0, tx.applied);
    }
  }

  @Test public void floatingSnapshotDoesNotResizeATaskStillOwnedByTheWindowManager() throws Throwable {
    shell.owned = false;
    var guard = submit(true);
    guard.start(request(surface, surface));
    assertEquals(1, stockStarts);
    assertEquals("snapshot-unowned", guard.report());
    assertEquals(0, start.scales + finish.scales);
  }

  @Test public void missingTaskLeashReleasesTheConversionWithoutClaimingTheFinishCallback() throws Throwable {
    var guard = submit(false);
    assertEquals(false, guard.start(request(null, null)));
    assertEquals(0, stockStarts);
    assertEquals(1, owner.cleanups);
    assertEquals(0, shell.entries);
    assertEquals(0, start.applied);
  }
}

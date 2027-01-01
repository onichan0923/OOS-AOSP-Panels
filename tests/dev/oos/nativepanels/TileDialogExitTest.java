package dev.oos.nativepanels;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class TileDialogExitTest {
  private final List<Dialog> open = new ArrayList<>();
  private int lookups;
  private final TileDialogExit exits = new TileDialogExit(() -> {
    lookups++;
    return open;
  });

  private static final class Animation {
    boolean running = true;
    int ends;
    boolean isRunning() { return running; }
    void end() { ends++; }
  }

  private static final class Dialog {
    final Object identity = new Object();
    final Animation animation = new Animation();
    boolean isDismissing;
    Object getDialogIdentity() { return identity; }
    Animation getAnimation() { return animation; }
  }

  private Dialog tile() {
    Dialog dialog = new Dialog();
    open.add(dialog);
    exits.track(dialog.identity);
    return dialog;
  }

  private enum State { IDLE, DIALOG_LAUNCH, ACTIVITY_LAUNCH }
  private static final class AnimationState {
    State state = State.DIALOG_LAUNCH;
    State getValue() { return state; }
  }
  private static final class Haptics {
    private final AnimationState tileAnimationState = new AnimationState();
    int ends;
    void onDialogDrawingEnd() {
      ends++;
      tileAnimationState.state = State.IDLE;
    }
  }
  private static class BoundReference {
    private final Object receiver;
    BoundReference(Object owner) { receiver = owner; }
  }
  private static final class DrawingEnd extends BoundReference {
    final Haptics owner;
    DrawingEnd(Haptics owner) { super(owner); this.owner = owner; }
    public void invoke() { owner.onDialogDrawingEnd(); }
  }
  private record Wrapper(Object $onDialogDrawingEnd) {}

  @Test public void homeAfterInternetDialogReleasesOnlyItsTileEvenAfterShadeClosed() {
    Haptics wifi = new Haptics(), bluetooth = new Haptics();
    var controller = new Wrapper(new DrawingEnd(wifi));
    exits.track(controller);
    exits.clear(); // Home already collapsed the shade before cancellation reached the controller.
    exits.finishCancelledDialog(controller, Haptics.class);
    exits.finishCancelledDialog(controller, Haptics.class);
    assertEquals(State.IDLE, wifi.tileAnimationState.state);
    assertEquals(1, wifi.ends);
    assertEquals(State.DIALOG_LAUNCH, bluetooth.tileAnimationState.state);
    assertEquals(1, exits.hapticResets());
    assertEquals(0, lookups);
  }

  @Test public void normalExitAndSubsequentActivityLaunchKeepTheirOwnState() {
    Haptics tile = new Haptics();
    var controller = new Wrapper(new DrawingEnd(tile));
    tile.onDialogDrawingEnd();
    exits.finishCancelledDialog(controller, Haptics.class);
    tile.tileAnimationState.state = State.ACTIVITY_LAUNCH;
    exits.finishCancelledDialog(controller, Haptics.class);
    assertEquals(1, tile.ends);
    assertEquals(State.ACTIVITY_LAUNCH, tile.tileAnimationState.state);
    assertEquals(0, exits.hapticResets());
  }

  @Test public void foreignOrMissingCallbacksAreIgnored() {
    Haptics tile = new Haptics();
    exits.finishCancelledDialog(new Wrapper(new DrawingEnd(tile)), Dialog.class);
    exits.finishCancelledDialog(new Wrapper(null), Haptics.class);
    exits.finishCancelledDialog(new Wrapper(new Object()), Haptics.class);
    exits.finishCancelledDialog(new Object(), Haptics.class);
    assertEquals(0, tile.ends);
    assertEquals(0, exits.hapticResets());
  }

  @Test public void collapseFinishesOnlyTheReturningTileAndOnlyOnce() throws Throwable {
    Dialog tile = tile();
    tile.isDismissing = true;
    Dialog unrelated = new Dialog();
    unrelated.isDismissing = true;
    open.add(unrelated);
    exits.expansion(1f, .99998f, .00002f, 0f);
    exits.expansion(.99998f, 1f, 0f, 0f);
    assertEquals(0, lookups);
    exits.expansion(1f, .96f, 0f, 0f);
    exits.expansion(.96f, 0f, 0f, 0f);
    assertEquals(1, lookups);
    assertEquals(1, tile.animation.ends);
    assertEquals(1, exits.finished());
    assertEquals(0, unrelated.animation.ends);
  }

  @Test public void fullGridCanFoldWhileTheNotificationShadeStaysOpen() throws Throwable {
    Dialog first = tile(), second = tile();
    first.isDismissing = second.isDismissing = true;
    exits.expansion(1f, 1f, 1f, .9f);
    assertEquals(1, first.animation.ends);
    assertEquals(1, second.animation.ends);
  }

  @Test public void neverEndAnEntranceOrRestartAnAlreadyCompletedAnimation() throws Throwable {
    Dialog launching = tile(), finished = tile();
    finished.isDismissing = true;
    finished.animation.running = false;
    exits.expansion(1f, 0f, 0f, 0f);
    assertEquals(0, launching.animation.ends);
    assertEquals(0, finished.animation.ends);
  }

  @Test public void replacingTheGridForgetsThePreviousSources() throws Throwable {
    Dialog tile = tile();
    tile.isDismissing = true;
    exits.clear();
    exits.expansion(1f, 0f, 0f, 0f);
    assertEquals(0, lookups);
    assertEquals(0, tile.animation.ends);
  }

  @Test public void missingRomApiIsNotRetriedOnEveryFrame() throws Throwable {
    TileDialogExit unsupported = new TileDialogExit(() -> {
      lookups++;
      throw new NoSuchMethodException();
    });
    unsupported.track(new Object());
    assertThrows(NoSuchMethodException.class, () -> unsupported.expansion(1f, .9f, 0f, 0f));
    unsupported.expansion(.9f, .4f, 0f, 0f);
    assertEquals(1, lookups);
  }
}

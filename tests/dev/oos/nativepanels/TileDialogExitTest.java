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

package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.content.Context;
import android.media.session.MediaSession;
import android.view.View;
import android.view.WindowInsets;
import java.util.List;
import org.junit.Test;

public class RomCompatibilityTest {
  static class Torch {
    void setFlashlightLevel(int value) {}
    void setFlashlightLevel$7(int value, boolean temporary) {}
    void setFlashlightLevelTemporary(int value, boolean temporary) {}
  }

  static class AmbiguousTorch {
    void setFlashlightLevel$4(int value, boolean temporary) {}
    void setFlashlightLevel$6(int value, boolean temporary) {}
  }

  @Test public void onlyTheExactTorchOperationIsEligible() throws Exception {
    assertEquals("setFlashlightLevel$7", FlashlightPanel.levelMethod(Torch.class).getName());
    assertThrows(NoSuchMethodException.class, () -> FlashlightPanel.levelMethod(AmbiguousTorch.class));
  }

  static class Settings {
    WindowInsets lambda$onCreate$3(View view, WindowInsets insets) { return insets; }
    WindowInsets lambda$onStart$0(View view, WindowInsets insets) { return insets; }
  }

  @Test public void settingsLayoutCallbackCanMoveOrDisappear() {
    assertEquals("lambda$onCreate$3", BluetoothDetailsHook.insetCallback(Settings.class).getName());
    assertNull(BluetoothDetailsHook.insetCallback(Object.class));
  }

  static class Current {
    View create(String pkg, boolean above, View anchor, boolean a, boolean b, boolean c,
        MediaSession.Token token, boolean d) { return null; }
    void create(String pkg, boolean above, View anchor, MediaSession.Token token) {}
  }

  static class Alternate {
    View create(String pkg, boolean above, View anchor, boolean extra, MediaSession.Token token) { return null; }
    void create(String pkg, boolean above, View anchor, Object input, MediaSession.Token token) {}
  }

  static class Unclear {
    void create(String pkg, boolean above, View anchor, MediaSession.Token token) {}
    void create(String pkg, boolean above, View anchor, MediaSession.Token token, boolean flag) {}
  }

  static class Unrelated {
    void create(String pkg, boolean above, View anchor, MediaSession.Token token, MediaSession.Token other) {}
    int create(String pkg, boolean above, View anchor, MediaSession.Token token) { return 1; }
  }

  @Test public void mediaKeepsKnownEntryAndFollowsTheUniqueTokenOnOtherBuilds() throws Exception {
    assertEquals(6, MediaOutputEntry.resolve(Current.class).tokenIndex());
    assertEquals(4, MediaOutputEntry.resolve(Alternate.class).tokenIndex());
    assertThrows(NoSuchMethodException.class, () -> MediaOutputEntry.resolve(Unclear.class));
    assertThrows(NoSuchMethodException.class, () -> MediaOutputEntry.resolve(Unrelated.class));
  }

  static class Privacy {}
  static class Privacy$showDialog$3 implements Runnable {
    Context original;
    Privacy controller;
    public void run() {}
  }
  static class Privacy$showDialog$3$2 implements Runnable {
    Context request;
    Privacy owner;
    List<?> items;
    public void run() {}
  }
  static class Missing {}
  static class Missing$showDialog$1 implements Runnable {
    Context request;
    Missing owner;
    public void run() {}
  }

  @Test public void privacyNeedsBothRequestAndUiCallbacks() throws Exception {
    var workers = PrivacyPanel.workers(Privacy.class);
    assertEquals(Privacy$showDialog$3.class, workers.query().run().getDeclaringClass());
    assertEquals("request", workers.ui().context().getName());
    assertEquals("owner", workers.ui().owner().getName());
    assertThrows(NoSuchMethodException.class, () -> PrivacyPanel.workers(Missing.class));
  }

  static class Renderer {
    static void CardCarouselContent$lambda$72$PagerContent(String model, Object shape) {}
  }

  static class Renderer$$ExternalSyntheticLambda12 {
    Object capture;
    int discriminator;
    Object invoke(Object layer) { return null; }
  }

  static class Renderer$$ExternalSyntheticLambda45 {
    Object a, b;
    Object invoke(Object value) { return null; }
  }

  @Test public void mediaFindsRenumberedPagerAndSingleCaptureCallback() throws Exception {
    assertEquals("CardCarouselContent$lambda$72$PagerContent",
        MediaCarouselCorners.pager(Renderer.class, String.class, Object.class).getName());
    assertEquals("capture", MediaCarouselCorners.clip(Renderer.class, String.class).shape().getName());
  }
}

package dev.oos.nativepanels;

import static org.junit.Assert.*;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ViewFlipper;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Proxy;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AospBouncerBackTest {
  enum Mode { Invalid, None, Pattern, Password, PIN, SimPin, SimPuk, PINFour, PINSix }

  static final class Host {
    final Host mPrimaryBouncerInteractor = this, mPrimaryBouncerView = this;
    final Host $securityContainerController = this, mSecurityViewFlipperController = this;
    final Host backActionInteractor = this, statusBarKeyguardViewManager = this;
    final Host statusBarKeyguardViewManagerProvider = this;
    final Window window = new Window();
    final ViewFlipper views;
    Mode mCurrentSecurityMode = Mode.Pattern;
    boolean fullyShowing = true, fullscreen;
    int hidden, updated, requests, keyboardHides;
    Dispatch committed;
    float progress;
    Host(Activity activity) {
      views = new ViewFlipper(activity) {
        @Override public OnBackInvokedDispatcher findOnBackInvokedDispatcherForChild(View child, View requester) {
          return window;
        }
      };
      WindowInsetsController insets = (WindowInsetsController) Proxy.newProxyInstance(getClass().getClassLoader(),
          new Class<?>[]{WindowInsetsController.class}, (proxy, method, args) -> {
            assertEquals("hide", method.getName());
            assertEquals(WindowInsets.Type.ime(), args[0]);
            keyboardHides++;
            return null;
          });
      views.addView(new View(activity) {
        @Override public WindowInsetsController getWindowInsetsController() { return insets; }
      });
      views.addView(new View(activity));
      activity.setContentView(views);
    }
    Host get() { return this; }
    boolean isFullyShowing() { return fullyShowing; }
    boolean needsFullscreenBouncer() { return fullscreen; }
    void onBackPressed() throws Throwable {
      requests++;
      if (committed != null) committed.run();
    }
    Host getDelegate() { return this; }
    OnBackAnimationCallback getBackCallback() {
      return new OnBackAnimationCallback() {
        @Override public void onBackProgressed(BackEvent event) { progress = event.getProgress(); }
        @Override public void onBackCancelled() { progress = 0f; }
        @Override public void onBackInvoked() { progress = 1f; }
      };
    }
    ViewFlipper getView() { return views; }
    void hideBouncer(boolean reset) {
      assertFalse(reset);
      hidden++;
      fullyShowing = false;
    }
    void updateStates() { assertFalse(fullyShowing); updated++; }
  }

  interface Dispatch { void run() throws Throwable; }
  private final AospBouncerBack back = new AospBouncerBack();
  private Host host;
  private int presses;

  @Before public void setUp() {
    host = new Host(Robolectric.buildActivity(Activity.class).setup().visible().get());
    back.track(host.views.getCurrentView(), Mode.Pattern);
  }

  private XposedInterface.Chain event(Object callback, Dispatch original) {
    return event(host, callback, original);
  }

  private XposedInterface.Chain event(Object target, Object callback, Dispatch original) {
    return (XposedInterface.Chain) Proxy.newProxyInstance(getClass().getClassLoader(),
        new Class<?>[]{XposedInterface.Chain.class}, (proxy, method, args) -> switch (method.getName()) {
          case "getThisObject" -> target;
          case "getArg" -> callback;
          case "proceed" -> { original.run(); yield null; }
          default -> throw new AssertionError(method);
        });
  }

  private static final long INPUT = 0x40L | 0x8L, IMMERSIVE = 0x40000000000L;

  private final class Detector {
    int mDisplayId;
    long mSysUiFlags;
    void publish(long state) throws Throwable {
      back.edge.update(event(this, state, () -> mSysUiFlags = state));
    }
    // The OOS lock-screen check runs before dispatching anything to the window.
    boolean acceptsEdge() {
      return (mSysUiFlags & 0x40L) == 0 || (mSysUiFlags & IMMERSIVE) != 0;
    }
  }

  @Test public void edgeCanReachTheRegisteredWindowEvenWhenShadeStateArrivesFirst() throws Throwable {
    back.edge.resolve(Detector.class);
    Detector detector = new Detector();
    detector.publish(INPUT);
    assertFalse(detector.acceptsEdge());
    View screen = host.views.getCurrentView();
    var binding = back.new WindowBack(screen);
    binding.bind(host, host.window);
    assertTrue(detector.acceptsEdge());
    assertEquals(INPUT | IMMERSIVE, detector.mSysUiFlags);
    binding.onBackCancelled();
    assertEquals(0, host.requests);
    assertTrue(detector.acceptsEdge());
    detector.publish(INPUT | 0x2L);
    assertTrue(detector.acceptsEdge());
    host.window.callback.onBackInvoked();
    assertEquals(1, host.requests);
    assertNull(host.window.callback);
    assertEquals(INPUT | 0x2L, detector.mSysUiFlags);
  }

  @Test public void edgeRequiresActiveInputAndPreservesTheLatestSystemState() throws Throwable {
    back.edge.resolve(Detector.class);
    Detector detector = new Detector(), secondary = new Detector();
    secondary.mDisplayId = 1;
    View screen = host.views.getCurrentView();
    var binding = back.new WindowBack(screen);
    host.fullscreen = true;
    binding.bind(host, host.window);
    detector.publish(INPUT);
    assertFalse(detector.acceptsEdge());
    host.fullscreen = false;
    binding.bind(host, host.window);
    assertTrue(detector.acceptsEdge());
    secondary.publish(INPUT);
    assertFalse(secondary.acceptsEdge());
    for (long flags : new long[]{0x40L, 0x8L, INPUT | 0x200L, INPUT | 0x200000L,
        INPUT | 0x8000000L, INPUT | 0x80000000L}) {
      detector.publish(flags);
      assertEquals(flags, detector.mSysUiFlags);
    }
    detector.publish(INPUT);
    assertTrue(detector.acceptsEdge());
    detector.publish(INPUT | IMMERSIVE);
    binding.onViewDetachedFromWindow(screen);
    assertEquals(INPUT | IMMERSIVE, detector.mSysUiFlags);
    detector.publish(INPUT);
    assertFalse(detector.acceptsEdge());
  }

  @Test public void replacingTheDetectorOrInputReleasesOnlyTheOldOwner() throws Throwable {
    back.edge.resolve(Detector.class);
    Detector first = new Detector(), second = new Detector();
    View old = host.views.getCurrentView(), next = host.views.getChildAt(1);
    back.edge.bind(old);
    first.publish(INPUT);
    second.publish(INPUT);
    assertFalse(first.acceptsEdge());
    assertTrue(second.acceptsEdge());
    host.views.setDisplayedChild(1);
    back.edge.bind(next);
    back.edge.release(old);
    assertTrue(second.acceptsEdge());
    back.edge.release(next);
    assertFalse(second.acceptsEdge());
  }

  private static final class Window implements OnBackInvokedDispatcher {
    OnBackInvokedCallback callback;
    int priority;
    @Override public void registerOnBackInvokedCallback(int p, OnBackInvokedCallback listener) {
      assertNull(callback);
      callback = listener;
      priority = p;
    }
    @Override public void unregisterOnBackInvokedCallback(OnBackInvokedCallback listener) {
      assertSame(callback, listener);
      callback = null;
    }
  }

  @Test public void bindingFollowsTheActualInputWindowAcrossVisibilityAndDetach() {
    PanelRuntime runtime = new PanelRuntime(null, getClass().getClassLoader());
    runtime.graph = host;
    AospBouncerBack wired = new AospBouncerBack();
    wired.install(runtime);
    View screen = host.views.getCurrentView();
    wired.track(screen, Mode.Pattern);
    wired.track(screen, Mode.Pattern);
    assertNotNull(wired.report(), host.window.callback);
    host.views.setVisibility(View.INVISIBLE);
    host.views.getViewTreeObserver().dispatchOnGlobalLayout();
    assertNull(host.window.callback);
    host.views.setVisibility(View.VISIBLE);
    host.views.getViewTreeObserver().dispatchOnGlobalLayout();
    assertNotNull(host.window.callback);
    host.views.removeView(screen);
    assertNull(host.window.callback);
    assertEquals(0, host.requests);
  }

  @Test public void windowCallbackReturnsOnlyFromTheDisplayedInput() throws Throwable {
    View screen = host.views.getCurrentView();
    Window window = new Window();
    var binding = back.new WindowBack(screen);
    host.fullyShowing = false;
    binding.bind(host, window);
    assertEquals(OnBackInvokedDispatcher.PRIORITY_OVERLAY, window.priority);
    assertEquals(0, host.requests);
    host.fullyShowing = true;
    var gesture = (OnBackAnimationCallback) window.callback;
    gesture.onBackStarted(new BackEvent(0, 50, 0f, BackEvent.EDGE_LEFT));
    gesture.onBackProgressed(new BackEvent(15, 50, .4f, BackEvent.EDGE_LEFT));
    assertEquals(.4f, host.progress, 0f);
    gesture.onBackCancelled();
    assertEquals(0f, host.progress, 0f);
    assertEquals(0, host.requests);
    assertSame(gesture, window.callback);
    gesture.onBackStarted(new BackEvent(100, 50, 0f, BackEvent.EDGE_RIGHT));
    gesture.onBackInvoked();
    gesture.onBackInvoked();
    assertEquals(1f, host.progress, 0f);
    assertEquals(1, host.requests);
    assertNull(window.callback);
    host.mCurrentSecurityMode = Mode.Password;
    back.track(screen, Mode.Password);
    binding.bind(host, window);
    assertEquals(OnBackInvokedDispatcher.PRIORITY_OVERLAY, window.priority);
    binding.onViewDetachedFromWindow(screen);
    assertNull(window.callback);
    assertEquals(1, host.requests);
  }

  @Test public void singlePasswordBackFadesThePageAndClosesTheImeOnlyAfterCommit() throws Throwable {
    View screen = host.views.getCurrentView();
    host.mCurrentSecurityMode = Mode.Password;
    back.track(screen, Mode.Password);
    attachScrim();
    View content = (View) host.views.getParent();
    View outer = (View) content.getParent();
    host.committed = () -> back.back(event(null, () -> {
      host.hideBouncer(false);
      outer.setVisibility(View.INVISIBLE);
    }));
    var binding = back.new WindowBack(screen);
    binding.bind(host, host.window);
    var callback = (OnBackAnimationCallback) host.window.callback;
    assertEquals(OnBackInvokedDispatcher.PRIORITY_OVERLAY, host.window.priority);
    callback.onBackStarted(new BackEvent(0, 10, 0f, BackEvent.EDGE_LEFT));
    callback.onBackProgressed(new BackEvent(20, 10, .4f, BackEvent.EDGE_LEFT));
    assertTrue(content.getScaleX() > .8f && content.getScaleX() < .92f);
    assertEquals(content.getScaleY(), content.getScaleX(), 0);
    assertEquals(1f, outer.getScaleX(), 0);
    callback.onBackCancelled();
    assertEquals(1f, content.getScaleX(), 0);
    assertEquals(1f, content.getScaleY(), 0);
    assertEquals(0, host.requests);
    assertEquals(0, host.keyboardHides);
    assertFalse(back.exiting(screen));
    callback.onBackStarted(new BackEvent(100, 10, 0f, BackEvent.EDGE_RIGHT));
    callback.onBackProgressed(new BackEvent(20, 10, 1f, BackEvent.EDGE_RIGHT));
    assertEquals(.8f, content.getScaleX(), .001f);
    callback.onBackInvoked();
    assertTrue(back.exiting(screen));
    assertEquals(.8f, content.getScaleY(), .001f);
    var exit = runningExit();
    exit.frame(.6f);
    assertEquals(0f, content.getAlpha(), 0f);
    assertEquals(204, outer.getBackground().getAlpha(), 1);
    assertEquals(0, host.hidden);
    assertEquals(0, host.keyboardHides);
    back.back(event(null, () -> fail("second Back must not redispatch")));
    exit.frame(.75f);
    assertEquals(1, host.keyboardHides);
    assertEquals(1, host.hidden);
    assertFalse(host.fullyShowing);
    exit.cancel();
    assertEquals(1f, content.getScaleX(), 0);
    assertEquals(1f, content.getScaleY(), 0);
    assertEquals(255, outer.getBackground().getAlpha());
  }

  @Test public void passwordKeyClosesTheKeyboardOnlyForTheActiveCancelablePassword() throws Throwable {
    View screen = host.views.getCurrentView();
    host.mCurrentSecurityMode = Mode.Password;
    back.track(screen, Mode.Password);
    host.committed = () -> back.back(event(null, () -> host.hideBouncer(false)));
    KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
    back.key(event(KeyEvent.changeFlags(up, KeyEvent.FLAG_CANCELED), () -> {}));
    host.fullscreen = true;
    back.key(event(up, () -> {}));
    assertEquals(0, host.keyboardHides);
    host.fullscreen = false;
    assertEquals(true, back.key(event(up, () -> {})));
    assertEquals(1, host.hidden);
    assertEquals(1, host.keyboardHides);
    assertFalse(host.fullyShowing);
  }

  @Test public void queuedBackCannotCloseAReplacementOrFullscreenInput() throws Throwable {
    View screen = host.views.getCurrentView();
    Window window = new Window();
    var binding = back.new WindowBack(screen);
    host.fullscreen = true;
    binding.bind(host, window);
    assertNull(window.callback);
    host.fullscreen = false;
    binding.bind(host, window);
    host.fullscreen = true;
    window.callback.onBackInvoked();
    assertNull(window.callback);
    host.fullscreen = false;
    binding.bind(host, window);
    host.mCurrentSecurityMode = Mode.SimPin;
    host.views.setDisplayedChild(1);
    binding.onGlobalLayout();
    assertNull(window.callback);
    assertEquals(0, host.requests);
  }

  @Test public void backKeyRetriesOnlyACommittedReleaseThatSystemUiSwallowed() throws Throwable {
    KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
    for (KeyEvent other : new KeyEvent[]{
        new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK),
        new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_VOLUME_UP),
        KeyEvent.changeFlags(up, KeyEvent.FLAG_CANCELED)}) {
      back.key(event(other, () -> presses++));
    }
    assertEquals(3, presses);
    assertEquals(0, host.requests);
    assertEquals(true, back.key(event(up, () -> presses++)));
    assertEquals(4, presses);
    assertEquals(1, host.requests);
    back.key(event(up, () -> back.back(event(null, () -> host.fullyShowing = false))));
    host.fullyShowing = true;
    back.key(event(up, () -> host.views.setDisplayedChild(1)));
    assertEquals(1, host.requests);
    assertEquals(0, host.hidden);
  }

  @Test public void resetWithoutAnimationClosesOnlyTheSameInputAfterSystemDispatch() throws Throwable {
    for (Mode mode : new Mode[]{Mode.Pattern, Mode.Password, Mode.PIN, Mode.PINFour, Mode.PINSix}) {
      host.mCurrentSecurityMode = mode;
      host.fullyShowing = true;
      back.track(host.views.getCurrentView(), mode);
      back.back(event(null, () -> {
        assertEquals(presses, host.hidden);
        presses++;
      }));
      assertEquals(presses, host.hidden);
      assertEquals(presses, host.updated);
    }
    assertEquals(1, host.keyboardHides);
  }

  @Test public void realRetractCallbackCompletesOnceWithoutInvokingTheEmptyAnimation() throws Throwable {
    back.back(event(null, () -> back.retract(event((Runnable) () -> {
      host.hideBouncer(false);
      host.updateStates();
    }, () -> fail("AOSP has no OOS retract animation")))));
    assertEquals(1, host.hidden);
    assertEquals(1, host.updated);
    assertTrue(back.report().contains("retractions=1"));
    assertTrue(back.report().contains("backResets=0"));
  }

  private FrameLayout attachScrim() {
    Activity activity = (Activity) host.views.getContext();
    FrameLayout shade = new FrameLayout(activity), outer = new FrameLayout(activity);
    FrameLayout content = new FrameLayout(activity);
    content.setId(View.generateViewId());
    outer.setId(View.generateViewId());
    activity.setContentView(shade);
    shade.addView(outer);
    outer.addView(content);
    content.addView(host.views);
    new AospBouncerSurface.Binding(host.views.getCurrentView(), outer.getId(), content.getId(), Color.RED).listen();
    shade.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY));
    shade.layout(0, 0, 320, 640);
    return shade;
  }

  private AospBouncerExit runningExit() throws Exception {
    return (AospBouncerExit) ((java.lang.ref.WeakReference<?>) Reflect.get(back, "exit")).get();
  }

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void committedBackFadesContentThenTheBackgroundAndOnlyDismissesOnce() throws Throwable {
    FrameLayout shade = attachScrim();
    View content = (View) host.views.getParent();
    View outer = (View) content.getParent();
    content.setTranslationY(7f);
    host.committed = () -> back.back(event(null, () -> back.retract(event((Runnable) () -> {
      host.hideBouncer(false);
      outer.setVisibility(View.INVISIBLE);
    }, () -> fail("unexpected OOS animation")))));
    back.back(event(null, () -> fail("should wait for the content fade")));
    AospBouncerExit exit = runningExit();
    assertNotNull(exit);
    exit.frame(.25f);
    assertEquals(.5f, content.getAlpha(), .01f);
    assertTrue(content.getTranslationY() > 7f);
    assertEquals(255, outer.getBackground().getAlpha());
    back.back(event(null, () -> fail("duplicate Back")));
    assertEquals(0, host.hidden);
    exit.frame(.5f);
    assertEquals(1, host.hidden);
    assertEquals(1f, content.getAlpha(), 0f);
    assertEquals(7f, content.getTranslationY(), 0f);
    exit.frame(.75f);
    Bitmap pixels = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888);
    shade.draw(new Canvas(pixels));
    assertEquals(128, Color.alpha(pixels.getPixel(20, 20)), 1);
    exit.cancel();
    pixels.eraseColor(0);
    shade.draw(new Canvas(pixels));
    assertEquals(0, pixels.getPixel(20, 20));
    assertEquals(1, host.requests);
    assertEquals(1, host.hidden);
  }

  @Test public void switchingToSimDuringTheFadeRestoresContentAndCancelsThePendingBack() throws Throwable {
    attachScrim();
    View content = (View) host.views.getParent();
    back.back(event(null, () -> fail("should wait for the content fade")));
    AospBouncerExit exit = runningExit();
    exit.frame(.25f);
    host.mCurrentSecurityMode = Mode.SimPin;
    host.views.setDisplayedChild(1);
    exit.frame(.6f);
    assertEquals(1f, content.getAlpha(), 0f);
    assertEquals(0f, content.getTranslationY(), 0f);
    assertEquals(0, host.requests);
    assertEquals(0, host.hidden);
  }

  @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
  public void asynchronousHideHasNoBlankFrameAndReopeningRemovesTheTail() throws Throwable {
    FrameLayout shade = attachScrim();
    View screen = host.views.getCurrentView();
    View content = (View) host.views.getParent();
    View outer = (View) content.getParent();
    AospBouncerExit exit = AospBouncerExit.create(screen, false, () -> true);
    assertNotNull(exit);
    exit.start();
    exit.frame(.6f);
    Bitmap pixels = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888);
    shade.draw(new Canvas(pixels));
    int beforeHide = pixels.getPixel(20, 20);
    assertEquals(204, Color.alpha(beforeHide), 1);
    outer.setVisibility(View.INVISIBLE);
    pixels.eraseColor(0);
    shade.draw(new Canvas(pixels));
    assertEquals(beforeHide, pixels.getPixel(20, 20));
    exit.frame(.7f);
    outer.setVisibility(View.VISIBLE);
    exit.frame(.8f);
    outer.setVisibility(View.INVISIBLE);
    pixels.eraseColor(0);
    shade.draw(new Canvas(pixels));
    assertEquals(0, pixels.getPixel(20, 20));
    assertEquals(1f, content.getAlpha(), 0f);
    assertEquals(255, outer.getBackground().getAlpha());
  }

  @Test public void avoidsDuplicateCleanupOrClosingAnInputThatReplacedTheOldOne() throws Throwable {
    back.back(event(null, () -> host.fullyShowing = false));
    host.fullyShowing = true;
    back.track(host.views.getChildAt(1), Mode.Pattern);
    back.back(event(null, () -> host.views.setDisplayedChild(1)));
    back.back(event(null, () -> host.mCurrentSecurityMode = Mode.SimPin));
    assertEquals(0, host.hidden);
    assertEquals(0, host.updated);
  }

  @Test public void fullscreenSimAndVendorViewsKeepSystemHandling() throws Throwable {
    host.fullscreen = true;
    back.back(event(null, () -> presses++));
    host.fullscreen = false;
    host.mCurrentSecurityMode = Mode.SimPin;
    host.views.setDisplayedChild(1);
    back.track(host.views.getCurrentView(), Mode.SimPin);
    back.back(event(null, () -> presses++));
    back.retract(event((Runnable) () -> fail("SIM callback belongs to OOS"), () -> presses++));
    host.mCurrentSecurityMode = Mode.Pattern;
    back.back(event(null, () -> presses++));
    assertEquals(4, presses);
    assertEquals(0, host.hidden);
  }
}

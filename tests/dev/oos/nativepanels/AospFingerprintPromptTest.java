package dev.oos.nativepanels;

import static org.junit.Assert.*;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.widget.ViewFlipper;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@LooperMode(LooperMode.Mode.PAUSED)
public class AospFingerprintPromptTest {
  enum Mode { Invalid, None, Pattern, Password, PIN, SimPin, SimPuk, PINFour, PINSix, LOCK_DEAD }
  enum Sensor { FINGERPRINT }
  static class Monitor {
    final Monitor mOplusKeyguardUpdateMonitor = this;
    boolean oos = true, enabled = true, allowed = true, enrolled = true, locked, secure;
    int user = 10, queries;
    static boolean isSupportUdfps() { return true; }
    Monitor getInstance(Context context) { return this; }
    boolean useOplusBiometricUnlock() { return oos; }
    boolean getIsSecureLockDeviceEnabled() { return secure; }
    boolean isFingerprintLockedOut() { return locked; }
    boolean isFingerprintUnlockEnable() { return enabled; }
    boolean isUnlockingWithBiometricAllowed(Sensor source) {
      assertSame(Sensor.FINGERPRINT, source);
      queries++;
      return allowed;
    }
    int getSelectedUserId() { return user; }
    boolean isFingerprintUnlockPossible(int id) { assertEquals(user, id); return enrolled; }
  }

  static class Host {
    final Object mKeyguardSecurityCallback = new Object();
    final Host mExt = this;
    Input controller;
    final Monitor mUpdateMonitor = new Monitor(), mSelectedUserInteractor = mUpdateMonitor;
    final ViewFlipper mView;
    Mode mCurrentSecurityMode = Mode.PINSix;
    Object mDismissAction, mAfterKeyguardGoneAction, lastCallback;
    int rebuilds;
    Host(Activity activity) {
      mView = new ViewFlipper(activity);
      mView.addView(new View(activity));
      mView.addView(new View(activity));
      activity.setContentView(mView);
    }
    void reinflateViewFlipper(Object callback) { lastCallback = callback; rebuilds++; }
  }

  static class Input {
    final Object mKeyguardSecurityCallback;
    final View mView;
    final Mode mSecurityMode;
    boolean mPaused, biometric = true, normal;
    Input(Host host) {
      mKeyguardSecurityCallback = host.mKeyguardSecurityCallback;
      mView = host.mView.getCurrentView();
      mSecurityMode = host.mCurrentSecurityMode;
    }
    Input getSwitcher() { return this; }
    boolean isStateBiometric() { return biometric; }
    boolean isStateNormal() { return normal; }
  }

  private final AospCredentialBouncer owner = new AospCredentialBouncer(null);
  private final AospFingerprintPrompt prompt = new AospFingerprintPrompt(owner);
  private final Object show = new Object();
  private Activity activity;
  private Host host;
  private Monitor monitor;
  private Input input;

  @Before public void setUp() throws Exception {
    activity = Robolectric.buildActivity(Activity.class).setup().get();
    host = new Host(activity);
    monitor = host.mUpdateMonitor;
    input = new Input(host);
    owner.updateChoice(true);
    Reflect.field(prompt.getClass(), "reinflate").set(prompt,
        Reflect.method(Host.class, "reinflateViewFlipper", Object.class));
    Reflect.field(prompt.getClass(), "supported").set(prompt, Reflect.method(Monitor.class, "isSupportUdfps"));
    Reflect.field(prompt.getClass(), "allowed").set(prompt,
        Reflect.method(Monitor.class, "isUnlockingWithBiometricAllowed", Sensor.class));
    Reflect.field(prompt.getClass(), "fingerprint").set(prompt, Sensor.FINGERPRINT);
    Reflect.field(prompt.getClass(), "fingerSwitch").set(prompt, monitor);
  }

  private boolean systemPage() {
    return prompt.useSystemPage(host.mKeyguardSecurityCallback, host.mCurrentSecurityMode);
  }

  private boolean open() {
    prompt.prepare(host, show, null);
    return systemPage();
  }

  private AospFingerprintPrompt.Request notification() {
    host.mDismissAction = new Object();
    assertTrue(open());
    AospFingerprintPrompt.Request request = prompt.biometric(input);
    assertNotNull(request);
    return request;
  }

  @Test public void directSwipeDisabledFeatureAndIneligibleFingerprintKeepCredentials() {
    assertFalse(open());
    assertEquals(0, monitor.queries);
    host.mDismissAction = new Object();
    owner.updateChoice(false);
    assertFalse(open());
    assertEquals(0, monitor.queries);
    owner.updateChoice(true);
    monitor.allowed = false;
    assertFalse(open());
    monitor.allowed = true;
    monitor.locked = true;
    assertFalse(open());
    monitor.locked = false;
    monitor.secure = true;
    assertFalse(open());
    monitor.secure = false;
    monitor.enabled = false;
    assertFalse(open());
    monitor.enabled = true;
    monitor.enrolled = false;
    assertFalse(open());
    monitor.enrolled = true;
    monitor.oos = false;
    assertFalse(open());
    monitor.oos = true;
    assertTrue(open());
    host.mDismissAction = null;
    assertFalse(open());
  }

  @Test public void ordinaryModesOnlyAndAsyncLookupsKeepTheSameInflater() {
    for (Mode mode : Mode.values()) {
      host.mDismissAction = new Object();
      host.mCurrentSecurityMode = mode;
      boolean expected = switch (mode) {
        case PIN, PINFour, PINSix, Password, Pattern -> true;
        default -> false;
      };
      assertEquals(mode.name(), expected, open());
      assertEquals(expected, systemPage());
      assertFalse(prompt.useSystemPage(new Object(), mode));
    }
  }

  @Test public void tapUsesOriginalShowCallbackOnceAndLeavesActionWithSystemUi() {
    var request = notification();
    Object action = host.mDismissAction;
    assertFalse(prompt.deferred(input));
    assertTrue(request.queue(input, true));
    assertTrue(request.queue(input, true));
    assertEquals(0, host.rebuilds);
    idle();
    assertEquals(1, host.rebuilds);
    assertSame(show, host.lastCallback);
    assertSame(action, host.mDismissAction);
    assertFalse(open());
    assertNull(prompt.biometric(input));
    host.mDismissAction = new Object();
    assertTrue(open());
  }

  @Test public void onlyAcceptedSwipeFromBiometricToNormalRebuilds() {
    var request = notification();
    assertFalse(request.queue(input, false));
    input.biometric = false;
    assertFalse(request.queue(input, false));
    input.normal = true;
    assertNull(prompt.biometric(input));
    assertTrue(request.queue(input, false));
    idle();
    assertEquals(1, host.rebuilds);
    assertFalse(systemPage());
  }

  @Test public void deferredActionIsOnlyReportedWhileItStillBelongsToThisPage() {
    Object action = host.mAfterKeyguardGoneAction = new Object();
    prompt.prepare(host, show, host);
    assertTrue(systemPage());
    assertTrue(prompt.deferred(input));
    assertNull(host.mDismissAction);
    host.mDismissAction = new Object();
    assertFalse(prompt.deferred(input));
    host.mDismissAction = null;
    assertSame(action, host.mAfterKeyguardGoneAction);
    host.mAfterKeyguardGoneAction = null;
    assertFalse(prompt.deferred(input));
    assertNull(prompt.biometric(input));
  }

  @Test public void cancellationUserSwitchAndAnotherNotificationInvalidateQueuedTaps() {
    assertTrue(notification().queue(input, true));
    host.mDismissAction = null;
    idle();
    assertTrue(notification().queue(input, true));
    monitor.user++;
    idle();
    assertTrue(notification().queue(input, true));
    host.mDismissAction = new Object();
    assertTrue(open());
    idle();
    assertTrue(notification().queue(input, true));
    owner.updateChoice(false);
    idle();
    assertEquals(0, host.rebuilds);
  }

  @Test public void rotationReusesOnlyTheShowCallbackAndDiscardsQueuedGesture() {
    assertTrue(notification().queue(input, true));
    prompt.prepare(host, null, null);
    assertTrue(systemPage());
    idle();
    assertEquals(0, host.rebuilds);
    assertTrue(prompt.biometric(input).queue(input, true));
    idle();
    assertSame(show, host.lastCallback);
    assertEquals(1, host.rebuilds);
  }

  @Test public void pausedHiddenDetachedAndSimPagesNeverReplaceTheActiveChallenge() {
    var request = notification();
    input.mPaused = true;
    assertNull(prompt.biometric(input));
    input.mPaused = false;
    host.mView.setDisplayedChild(1);
    assertNull(prompt.biometric(input));
    host.mView.setDisplayedChild(0);
    assertTrue(request.queue(input, true));
    host.mCurrentSecurityMode = Mode.SimPin;
    idle();
    assertEquals(0, host.rebuilds);
    assertFalse(systemPage());
    host.mCurrentSecurityMode = Mode.PINSix;
    assertTrue(request.queue(input, true));
    activity.setContentView(new View(activity));
    idle();
    assertFalse(systemPage());
    assertEquals(0, host.rebuilds);
  }

  @Test public void detachedGestureTargetIsReleasedOnlyForItsOwnContainer() {
    host.controller = input;
    AospFingerprintPrompt.releaseDetachedInput(host);
    assertSame(input, host.controller);
    host.mView.removeView(input.mView);
    Host other = new Host(activity);
    other.controller = input;
    AospFingerprintPrompt.releaseDetachedInput(other);
    assertSame(input, other.controller);
    AospFingerprintPrompt.releaseDetachedInput(host);
    assertNull(host.controller);
  }

  @Test public void ignoredSwipeAndInterruptedInflationCannotStartANewPrompt() {
    host.mDismissAction = new Object();
    prompt.prepare(host, show, null);
    assertFalse(prompt.useSystemPage(host.mKeyguardSecurityCallback, Mode.Pattern));
    host.mDismissAction = null;
    assertFalse(systemPage());
    var request = notification();
    assertFalse(request.queue(input, false));
    host.mView.setVisibility(View.GONE);
    assertNull(prompt.biometric(input));
    idle();
    assertEquals(0, host.rebuilds);
  }

  private void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
}
